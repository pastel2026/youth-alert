package kr.youthalert;

import android.content.Context;
import android.content.SharedPreferences;
import java.io.*;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.json.*;

/** 공고 목록 내려받기, 보관, 새 공고와 바뀐 일정 찾기 */
final class Feed {
    static final String URL_FEED = "https://raw.githubusercontent.com/pastel2026/youth-alert/main/feed/items.json";
    private static final int MAX = 4 * 1024 * 1024;

    static SharedPreferences prefs(Context c) { return c.getSharedPreferences("app", Context.MODE_PRIVATE); }

    static String read(InputStream in) throws IOException {
        try (InputStream i = in) {
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            byte[] b = new byte[16384];
            for (int n; (n = i.read(b)) > 0; ) { o.write(b, 0, n); if (o.size() > MAX) throw new IOException("too large"); }
            return o.toString("UTF-8");
        }
    }

    static JSONObject parse(String s) throws JSONException {
        JSONObject f = new JSONObject(s);
        JSONArray a = f.getJSONArray("items");
        if (a.length() == 0) throw new JSONException("empty");
        for (int i = 0; i < a.length(); i++) { a.getJSONObject(i).getString("id"); a.getJSONObject(i).getString("title"); }
        return f;
    }

    /** 내려받은 목록과 앱에 든 목록 중 더 최근 것 */
    static synchronized JSONObject current(Context c) throws Exception {
        JSONObject bundled = parse(read(c.getAssets().open("feed.json")));
        File f = new File(c.getFilesDir(), "feed.json");
        if (f.exists()) try {
            JSONObject got = parse(read(new FileInputStream(f)));
            if (got.optString("updated").compareTo(bundled.optString("updated")) >= 0) return got;
        } catch (Exception e) { f.delete(); }
        return bundled;
    }

    static String get(String url) throws IOException {
        HttpURLConnection h = (HttpURLConnection) new URL(url).openConnection();
        h.setConnectTimeout(15000); h.setReadTimeout(20000); h.setUseCaches(false);
        try {
            if (h.getResponseCode() != 200) throw new IOException("HTTP " + h.getResponseCode());
            return read(h.getInputStream());
        } finally { h.disconnect(); }
    }

    static JSONObject download(Context c) throws Exception {
        String s = get(URL_FEED);
        JSONObject f = parse(s);
        synchronized (Feed.class) {
            File t = new File(c.getFilesDir(), "feed.tmp");
            try (FileOutputStream o = new FileOutputStream(t)) { o.write(s.getBytes(StandardCharsets.UTF_8)); }
            if (!t.renameTo(new File(c.getFilesDir(), "feed.json"))) throw new IOException("save failed");
        }
        prefs(c).edit().putLong("checked", System.currentTimeMillis()).apply();
        return f;
    }

    /** 날짜가 바뀌었는지 비교할 값. index.html 의 sig() 와 같은 규칙 */
    static String sig(JSONObject i) {
        StringBuilder b = new StringBuilder(i.optString("start") + "|" + i.optString("end") + "|" + i.optString("time"));
        JSONArray s = i.optJSONArray("steps");
        for (int k = 0; s != null && k < s.length(); k++) {
            JSONArray p = s.optJSONArray(k);
            if (p != null && p.length() > 1) b.append('|').append(p.optString(0)).append('=').append(p.optString(1));
        }
        return b.toString();
    }

    static String today() {
        java.text.SimpleDateFormat f = new java.text.SimpleDateFormat("yyyy-MM-dd", Locale.US);
        return f.format(new Date());
    }

    /** 새 공고를 찾아 돌려주고, 본 것으로 기록한다. 처음에는 기록만 한다. */
    static synchronized List<JSONObject> takeNew(Context c, JSONObject feed) throws JSONException {
        SharedPreferences p = prefs(c);
        boolean first = !p.contains("seen");
        Set<String> seen = new HashSet<>(p.getStringSet("seen", Collections.emptySet()));
        String milEnd = p.getString("milEnd", ""), now = today();
        List<JSONObject> out = new ArrayList<>();
        JSONArray a = feed.getJSONArray("items");
        for (int k = 0; k < a.length(); k++) {
            JSONObject i = a.getJSONObject(k);
            if (!seen.add(i.getString("id")) || first) continue;
            String end = i.optString("end");
            if (!end.isEmpty() && end.compareTo(now) < 0) continue;
            if ("군인".equals(i.optString("cat")) && !milEnd.isEmpty() && now.compareTo(milEnd) > 0) continue;
            out.add(i);
        }
        p.edit().putStringSet("seen", seen).apply();
        return out;
    }

    /** 캘린더에 넣은 뒤 날짜가 바뀐 공고. 같은 변경은 한 번만 알린다. */
    static synchronized List<JSONObject> takeChanged(Context c, JSONObject feed) throws JSONException {
        JSONObject cal = new JSONObject(prefs(c).getString("cal", "{}"));
        List<JSONObject> out = new ArrayList<>();
        JSONArray a = feed.getJSONArray("items");
        for (int k = 0; k < a.length(); k++) {
            JSONObject i = a.getJSONObject(k), r = cal.optJSONObject(i.getString("id"));
            if (r == null) continue;
            String s = sig(i);
            if (s.equals(r.optString("sig")) || s.equals(r.optString("asked"))) continue;
            r.put("asked", s);
            out.add(i);
        }
        if (!out.isEmpty()) prefs(c).edit().putString("cal", cal.toString()).apply();
        return out;
    }
}
