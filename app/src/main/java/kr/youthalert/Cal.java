package kr.youthalert;

import android.content.*;
import android.database.Cursor;
import android.provider.CalendarContract.*;
import java.time.*;
import java.util.ArrayList;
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
                .withValue(Events.DESCRIPTION, d.optString("note")).withValue(Events.HAS_ALARM, 1);
            int before;
            if (t.isEmpty()) {
                long s = day.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli();
                b.withValue(Events.ALL_DAY, 1).withValue(Events.DTSTART, s).withValue(Events.DTEND, s + 86400000L).withValue(Events.EVENT_TIMEZONE, "UTC");
                before = 15 * 60; // 전날 오전 9시
            } else {
                long end = day.atTime(LocalTime.parse(t)).atZone(KST).toInstant().toEpochMilli();
                b.withValue(Events.DTSTART, end - 3600000L).withValue(Events.DTEND, end).withValue(Events.EVENT_TIMEZONE, KST.getId());
                before = 120; // 마감 3시간 전
            }
            at.add(ops.size());
            int ref = ops.size();
            ops.add(b.build());
            ops.add(ContentProviderOperation.newInsert(Reminders.CONTENT_URI).withValueBackReference(Reminders.EVENT_ID, ref)
                .withValue(Reminders.MINUTES, before).withValue(Reminders.METHOD, Reminders.METHOD_ALERT).build());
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
