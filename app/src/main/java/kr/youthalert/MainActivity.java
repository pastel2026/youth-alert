package kr.youthalert;

import android.Manifest;
import android.app.Activity;
import android.content.*;
import android.content.pm.*;
import android.net.Uri;
import android.os.*;
import android.view.*;
import android.webkit.*;
import org.json.*;

public class MainActivity extends Activity {
    private static final String HOME = "file:///android_asset/index.html";
    private WebView web;
    private boolean ready;
    private String pending = "";
    private volatile int shown; // 지금 보이는 화면 번호. 0 이면 앱에 든 화면
    private volatile boolean drawn;
    private final Handler main = new Handler(Looper.getMainLooper());

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        if ((getApplicationInfo().flags & ApplicationInfo.FLAG_DEBUGGABLE) != 0) WebView.setWebContentsDebuggingEnabled(true);
        web = new WebView(this);
        web.setBackgroundColor(0xff0d0f11);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true); s.setDomStorageEnabled(true); s.setTextZoom(100);
        s.setAllowFileAccessFromFileURLs(false); s.setAllowUniversalAccessFromFileURLs(false);
        web.setWebViewClient(new WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) { // 다른 주소는 모두 브라우저에서 연다
                Uri u = r.getUrl();
                if ("https".equals(u.getScheme())) try { startActivity(new Intent(Intent.ACTION_VIEW, u)); } catch (ActivityNotFoundException ignored) { }
                return true;
            }
            @Override public void onPageFinished(WebView v, String u) { ready = true; flush(); }
        });
        web.addJavascriptInterface(new Bridge(), "YouthApp");
        setContentView(web);
        web.setOnApplyWindowInsetsListener((v, in) -> { // 안드로이드 15 의 화면 끝까지 그리기에 맞춰 여백을 둔다
            if (Build.VERSION.SDK_INT >= 30) {
                android.graphics.Insets x = in.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout() | WindowInsets.Type.ime());
                ((ViewGroup.MarginLayoutParams) v.getLayoutParams()).setMargins(x.left, x.top, x.right, x.bottom);
                v.requestLayout();
                return WindowInsets.CONSUMED;
            }
            return in;
        });
        getWindow().getDecorView().setBackgroundColor(0xff0d0f11);
        take(getIntent());
        load();
        CheckJob.schedule(this);
        try { Feed.takeNew(this, Feed.current(this)); } catch (Exception ignored) { } // 화면으로 본 공고는 다시 알리지 않는다
        if (!Feed.prefs(this).contains("alarms")) { // 알림 때를 고르기 전에 넣은 일정에도 당일 알림을 더한다. 한 번만 한다
            boolean any = !"{}".equals(Feed.prefs(this).getString("cal", "{}"));
            if (!any || calOk()) try {
                if (any) Cal.applyAlarms(this);
                Feed.prefs(this).edit().putString("alarms", Cal.alarms(this)).apply();
            } catch (Exception e) { android.util.Log.e("youth", "alarms", e); }
        }
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 2);
    }

    private void load() {
        ready = false; drawn = false;
        JSONObject u = Ui.stored(this);
        if (!Ui.usable(this, u)) { shown = 0; web.loadUrl(HOME); return; }
        int n = shown = u.optInt("ui");
        web.loadDataWithBaseURL(HOME, u.optString("html"), "text/html", "utf-8", HOME);
        main.postDelayed(() -> { // 받아온 화면이 그려지지 않으면 앱에 든 화면으로 돌아간다
            if (shown != n || drawn || isDestroyed()) return;
            Feed.prefs(this).edit().putInt("uiBad", n).commit();
            load();
        }, 12000);
    }
    private void refreshNow() {
        new Thread(() -> {
            boolean ok = true;
            try { CheckJob.check(getApplicationContext()); } catch (Exception e) { ok = false; }
            js("onFeed", String.valueOf(ok));
            JSONObject u = Ui.stored(this);
            if (Ui.usable(this, u) && u.optInt("ui") > shown) js("onUi", "true");
        }).start();
    }

    private void take(Intent i) { String o = i == null ? null : i.getStringExtra("open"); if (o != null) { pending = o; i.removeExtra("open"); } }
    private void flush() { if (ready && !pending.isEmpty()) { js("onOpen", JSONObject.quote(pending)); pending = ""; } }
    private void js(String fn, String arg) { runOnUiThread(() -> web.evaluateJavascript("window." + fn + "&&window." + fn + "(" + arg + ")", null)); }
    @Override protected void onNewIntent(Intent i) { super.onNewIntent(i); take(i); flush(); }
    @Override protected void onResume() { super.onResume(); if (!ready) return; js("onFeed", "true"); if (System.currentTimeMillis() - Feed.prefs(this).getLong("checked", 0) > 600000) refreshNow(); }
    @Override public void onBackPressed() { web.evaluateJavascript("!!(window.onBack&&window.onBack())", r -> { if (!"true".equals(r)) finish(); }); }
    @Override public void onRequestPermissionsResult(int code, String[] p, int[] g) {
        if (code == 1) js("onCalPerm", String.valueOf(calOk()));
    }
    private boolean calOk() {
        return checkSelfPermission(Manifest.permission.WRITE_CALENDAR) == PackageManager.PERMISSION_GRANTED
            && checkSelfPermission(Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED;
    }

    /** 앱에 든 화면(index.html)만 부를 수 있다 */
    private class Bridge {
        private final Context c = MainActivity.this;
        @JavascriptInterface public String feed() { try { return Feed.current(c).toString(); } catch (Exception e) { return ""; } }
        @JavascriptInterface public long checked() { return Feed.prefs(c).getLong("checked", 0); }
        @JavascriptInterface public void refresh() { refreshNow(); }
        @JavascriptInterface public void drawn() { drawn = true; }
        @JavascriptInterface public void reload() { runOnUiThread(() -> load()); }
        /** 앱 번호, 보이는 화면 번호, 새 설치 파일 번호 */
        @JavascriptInterface public String info() { return "{\"app\":" + Ui.version(c) + ",\"ui\":" + shown + ",\"apk\":" + Ui.newApk(c) + "}"; }
        @JavascriptInterface public boolean calPerm() { return calOk(); }
        @JavascriptInterface public void askCal() {
            runOnUiThread(() -> requestPermissions(new String[]{Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR}, 1));
        }
        @JavascriptInterface public void settings() {
            startActivity(new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName())));
        }
        @JavascriptInterface public String calendars() { try { return Cal.list(c).toString(); } catch (Exception e) { return "[]"; } }
        @JavascriptInterface public String calState() { return Feed.prefs(c).getString("cal", "{}"); }
        /** 넣은 일정 수. 실패하면 -1 */
        @JavascriptInterface public int put(String calId, String d, String sig) {
            try { return Cal.put(c, Long.parseLong(calId), new JSONObject(d), sig); } catch (Exception e) { android.util.Log.e("youth", "put", e); return -1; }
        }
        @JavascriptInterface public String alarms() { return Cal.alarms(c); }
        /** 알림 때를 저장하고, 이미 넣은 일정도 바꾼다. 바꾼 일정 수, 실패하면 -1 */
        @JavascriptInterface public int setAlarms(String v) {
            Feed.prefs(c).edit().putString("alarms", v).commit();
            try { return calOk() ? Cal.applyAlarms(c) : 0; } catch (Exception e) { android.util.Log.e("youth", "alarms", e); return -1; }
        }
        @JavascriptInterface public boolean remove(String id) { try { Cal.remove(c, id); return true; } catch (Exception e) { return false; } }
        @JavascriptInterface public void keep(String id, String sig) { try { Cal.keep(c, id, sig); } catch (Exception ignored) { } }
        @JavascriptInterface public void milEnd(String d) { Feed.prefs(c).edit().putString("milEnd", d).apply(); }
    }
}
