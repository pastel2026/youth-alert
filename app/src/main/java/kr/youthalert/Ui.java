package kr.youthalert;

import android.content.Context;
import java.io.*;
import java.nio.charset.StandardCharsets;
import org.json.*;

/** 시험을 통과한 최신 화면(ui/latest.json)을 받아 두고, 쓸 수 있으면 앱에 든 화면 대신 보여 준다 */
final class Ui {
    /** 화면이 부르는 휴대폰 기능의 묶음 번호. Bridge 에 기능을 더하면 올린다 */
    static final int API = 2;
    static final String URL_UI = "https://raw.githubusercontent.com/pastel2026/youth-alert/main/ui/latest.json";

    static int version(Context c) {
        try { return (int) c.getPackageManager().getPackageInfo(c.getPackageName(), 0).getLongVersionCode(); } catch (Exception e) { return 0; }
    }

    static JSONObject stored(Context c) {
        try { return new JSONObject(Feed.read(new FileInputStream(new File(c.getFilesDir(), "ui.json")))); } catch (Exception e) { return null; }
    }

    /** 앱에 든 화면보다 새롭고, 이 앱에서 돌아가고, 문제가 없던 화면만 쓴다 */
    static boolean usable(Context c, JSONObject u) {
        return u != null && u.optInt("ui") > version(c) && u.optInt("api", 999) <= API
            && u.optInt("ui") != Feed.prefs(c).getInt("uiBad", 0) && u.optString("html").contains("</html>");
    }

    static void download(Context c) throws Exception {
        String s = Feed.get(URL_UI);
        JSONObject u = new JSONObject(s), old = stored(c);
        if (old != null && old.optInt("ui") >= u.getInt("ui")) return;
        File t = new File(c.getFilesDir(), "ui.tmp");
        try (FileOutputStream o = new FileOutputStream(t)) { o.write(s.getBytes(StandardCharsets.UTF_8)); }
        if (!t.renameTo(new File(c.getFilesDir(), "ui.json"))) throw new IOException("save failed");
    }

    /** 새 설치 파일 번호. 없으면 0. */
    static int newApk(Context c) {
        JSONObject u = stored(c);
        int n = u == null ? 0 : u.optInt("apk");
        return n > version(c) ? n : 0;
    }
}
