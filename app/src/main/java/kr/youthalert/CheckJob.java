package kr.youthalert;

import android.Manifest;
import android.app.*;
import android.app.job.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.os.Build;
import java.util.List;
import org.json.JSONObject;

/** 한 시간에 한 번쯤 공고 목록 파일을 확인하고 알림을 띄운다 */
public class CheckJob extends JobService {
    static final int JOB = 1;
    private volatile Thread worker;

    static void schedule(Context c) {
        JobScheduler s = c.getSystemService(JobScheduler.class);
        if (s.getPendingJob(JOB) != null) return;
        s.schedule(new JobInfo.Builder(JOB, new ComponentName(c, CheckJob.class))
            .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).setPeriodic(60 * 60 * 1000L).setPersisted(true).build());
    }

    @Override public boolean onStartJob(JobParameters p) {
        worker = new Thread(() -> {
            boolean retry = false;
            try { check(this); } catch (Exception e) { retry = true; }
            jobFinished(p, retry);
        });
        worker.start();
        return true;
    }

    @Override public boolean onStopJob(JobParameters p) { return true; }

    static synchronized void check(Context c) throws Exception {
        try { Ui.download(c); } catch (Exception ignored) { } // 화면을 못 받아도 공고는 확인한다
        int apk = Ui.newApk(c);
        if (apk > Feed.prefs(c).getInt("apkTold", 0)) {
            note(c, 20, "앱 새 버전이 나왔어요", "눌러서 앱을 열고 새 버전을 내려받으세요.", "all");
            Feed.prefs(c).edit().putInt("apkTold", apk).apply();
        }
        JSONObject f = Feed.download(c);
        List<JSONObject> n = Feed.takeNew(c, f), ch = Feed.takeChanged(c, f);
        if (n.size() == 1) note(c, 10, "새 공고: " + n.get(0).optString("title"), line(n.get(0)), n.get(0).optString("id"));
        else if (n.size() > 1) {
            StringBuilder b = new StringBuilder();
            for (int i = 0; i < Math.min(6, n.size()); i++) b.append(i > 0 ? "\n" : "").append(n.get(i).optString("title"));
            note(c, 10, "새 공고 " + n.size() + "건", b.toString(), "new");
        }
        for (JSONObject i : ch) note(c, 100 + Math.abs(i.optString("id").hashCode() % 10000), "일정이 바뀌었어요: " + i.optString("title"),
            "캘린더 일정도 바꿀지 눌러서 정해 주세요.", i.optString("id"));
    }

    private static String line(JSONObject i) {
        String e = i.optString("end");
        return i.optString("cat") + (e.isEmpty() ? "" : " · " + e + " 마감") + "\n지원 가능 대상: " + i.optString("target");
    }

    static void note(Context c, int id, String title, String text, String open) {
        if (Build.VERSION.SDK_INT >= 33 && c.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return;
        NotificationManager m = c.getSystemService(NotificationManager.class);
        m.createNotificationChannel(new NotificationChannel("news", "새 공고와 일정 변경", NotificationManager.IMPORTANCE_DEFAULT));
        Intent in = new Intent(c, MainActivity.class).putExtra("open", open).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        PendingIntent pi = PendingIntent.getActivity(c, id, in, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        m.notify(id, new Notification.Builder(c, "news").setSmallIcon(R.drawable.ic_note).setColor(0xffe8251a).setContentTitle(title)
            .setContentText(text).setStyle(new Notification.BigTextStyle().bigText(text)).setContentIntent(pi).setAutoCancel(true).build());
    }
}
