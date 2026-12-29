package kr.youthalert;

import android.content.*;
import android.database.Cursor;
import android.provider.CalendarContract.*;
import java.time.*;
import java.util.*;
import org.json.*;

/** 폰에 있는 캘린더(삼성 캘린더가 보여 주는 저장소)에 일정을 넣고 바꾼다 */
final class Cal {
    static final ZoneId KST = ZoneId.of("Asia/Seoul");

    static JSONArray list(Context c) throws JSONException {
        JSONArray a = new JSONArray();
        String[] col = {Calendars._ID, Calendars.CALENDAR_DISPLAY_NAME, Calendars.ACCOUNT_NAME, Calendars.ACCOUNT_TYPE};
        try (Cursor q = c.getContentResolver().query(Calendars.CONTENT_URI, col, Calendars.CALENDAR_ACCESS_LEVEL + ">=500", null, Calendars._ID)) {
            while (q != null && q.moveToNext()) a.put(new JSONObject().put("id", q.getLong(0)).put("name", q.getString(1))
                .put("account", q.getString(2)).put("google", "com.google".equals(q.getString(3))));
        }
        return a;
    }

    static String alarms(Context c) { return Feed.prefs(c).getString("alarms", "day,prev,h3"); }

    /** 고른 알림 때를 일정 시작 몇 분 전인지로 바꾼다. 하루 종일 일정의 당일 오전 9시는 시작(0시) 뒤라서 음수다. */
    static TreeSet<Integer> minutes(Context c, String t) {
        List<String> on = Arrays.asList(alarms(c).split(","));
        TreeSet<Integer> m = new TreeSet<>();
        int nine; // 그날 오전 9시가 일정 시작 몇 분 전인가. 시각이 있는 일정은 마감 1시간 전에 시작한다
        if (t.isEmpty()) nine = -540;
        else {
            LocalTime e = LocalTime.parse(t);
            nine = e.getHour() * 60 + e.getMinute() - 60 - 540;
            if (on.contains("h3")) m.add(120);
        }
        if (on.contains("day") && (t.isEmpty() || nine >= 0)) m.add(nine);
        else if (on.contains("day")) m.add(0); // 오전 10시 전에 마감하면 마감 1시간 전에 알린다
        if (on.contains("prev")) m.add(nine + 1440);
        if (on.contains("d3")) m.add(nine + 3 * 1440);
        return m;
    }

    /** 이미 넣은 일정의 알림도 지금 고른 때로 바꾼다. 바꾼 일정 수를 돌려준다. */
    static synchronized int applyAlarms(Context c) throws Exception {
        JSONObject all = new JSONObject(Feed.prefs(c).getString("cal", "{}"));
        ArrayList<ContentProviderOperation> ops = new ArrayList<>();
        int n = 0;
        for (Iterator<String> it = all.keys(); it.hasNext(); ) {
            JSONObject r = all.getJSONObject(it.next());
            JSONArray ids = r.getJSONArray("events"), when = r.getJSONArray("when");
            for (int i = 0; i < ids.length() && i < when.length(); i++) {
                long id = ids.getLong(i);
                try (Cursor q = c.getContentResolver().query(ContentUris.withAppendedId(Events.CONTENT_URI, id), new String[]{Events._ID}, Events.DELETED + "=0", null, null)) {
                    if (q == null || !q.moveToFirst()) continue; // 캘린더에서 직접 지운 일정
                }
                ops.add(ContentProviderOperation.newDelete(Reminders.CONTENT_URI).withSelection(Reminders.EVENT_ID + "=?", new String[]{String.valueOf(id)}).build());
                for (int m : minutes(c, when.getJSONObject(i).optString("t"))) ops.add(ContentProviderOperation.newInsert(Reminders.CONTENT_URI)
                    .withValue(Reminders.EVENT_ID, id).withValue(Reminders.MINUTES, m).withValue(Reminders.METHOD, Reminders.METHOD_ALERT).build());
                n++;
            }
        }
        if (!ops.isEmpty()) c.getContentResolver().applyBatch("com.android.calendar", ops);
        return n;
    }

    /** 같은 공고를 다시 넣으면 앞서 넣은 일정을 새 일정으로 바꾼다 */
    static synchronized int put(Context c, long calId, JSONObject d, String sig) throws Exception {
        SharedPreferences p = Feed.prefs(c);
        JSONObject all = new JSONObject(p.getString("cal", "{}"));
        String id = d.getString("id");
        ArrayList<ContentProviderOperation> ops = new ArrayList<>();
        JSONObject old = all.optJSONObject(id);
        JSONArray prev = old == null ? null : old.optJSONArray("events");
        for (int i = 0; prev != null && i < prev.length(); i++)
            ops.add(ContentProviderOperation.newDelete(ContentUris.withAppendedId(Events.CONTENT_URI, prev.getLong(i))).build());
        JSONArray ev = d.getJSONArray("events");
        ArrayList<Integer> at = new ArrayList<>();
        for (int i = 0; i < ev.length(); i++) {
            JSONObject e = ev.getJSONObject(i);
            LocalDate day = LocalDate.parse(e.getString("d"));
            String t = e.optString("t");
            ContentProviderOperation.Builder b = ContentProviderOperation.newInsert(Events.CONTENT_URI)
                .withValue(Events.CALENDAR_ID, calId).withValue(Events.TITLE, "[" + e.getString("k") + "] " + d.getString("title"))
                .withValue(Events.DESCRIPTION, d.optString("note"));
            if (t.isEmpty()) {
                long s = day.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli();
                b.withValue(Events.ALL_DAY, 1).withValue(Events.DTSTART, s).withValue(Events.DTEND, s + 86400000L).withValue(Events.EVENT_TIMEZONE, "UTC");
            } else {
                long end = day.atTime(LocalTime.parse(t)).atZone(KST).toInstant().toEpochMilli();
                b.withValue(Events.DTSTART, end - 3600000L).withValue(Events.DTEND, end).withValue(Events.EVENT_TIMEZONE, KST.getId());
            }
            int ref = ops.size();
            at.add(ref);
            ops.add(b.build());
            for (int m : minutes(c, t)) ops.add(ContentProviderOperation.newInsert(Reminders.CONTENT_URI).withValueBackReference(Reminders.EVENT_ID, ref)
                .withValue(Reminders.MINUTES, m).withValue(Reminders.METHOD, Reminders.METHOD_ALERT).build());
        }
        ContentProviderResult[] r = c.getContentResolver().applyBatch("com.android.calendar", ops);
        JSONArray ids = new JSONArray();
        for (int i : at) ids.put(ContentUris.parseId(r[i].uri));
        all.put(id, new JSONObject().put("events", ids).put("sig", sig).put("when", d.getJSONArray("events")));
        p.edit().putString("cal", all.toString()).commit();
        return ids.length();
    }

    static synchronized void remove(Context c, String id) throws Exception {
        SharedPreferences p = Feed.prefs(c);
        JSONObject all = new JSONObject(p.getString("cal", "{}")), r = all.optJSONObject(id);
        if (r == null) return;
        JSONArray e = r.getJSONArray("events");
        for (int i = 0; i < e.length(); i++) c.getContentResolver().delete(ContentUris.withAppendedId(Events.CONTENT_URI, e.getLong(i)), null, null);
        all.remove(id);
        p.edit().putString("cal", all.toString()).commit();
    }

    static synchronized void keep(Context c, String id, String sig) throws JSONException {
        JSONObject all = new JSONObject(Feed.prefs(c).getString("cal", "{}")), r = all.optJSONObject(id);
        if (r != null) { r.put("sig", sig); Feed.prefs(c).edit().putString("cal", all.toString()).commit(); }
    }
}
