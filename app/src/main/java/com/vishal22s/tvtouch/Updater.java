package com.vishal22s.tvtouch;

import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInstaller;
import android.os.Build;
import android.provider.Settings;
import android.net.Uri;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Self-update: installs the newest GitHub build, so no PC is needed after the first install. */
public class Updater extends BroadcastReceiver {
    static final String RELEASE = "https://api.github.com/repos/vishal22s/TVtouch/releases/tags/latest";

    static void check(Context c, boolean manual) {
        Context app = c.getApplicationContext();
        new Thread(() -> {
            try {
                JSONObject r = new JSONObject(new String(get(RELEASE), "UTF-8"));
                Matcher m = Pattern.compile("versionCode=(\\d+)").matcher(r.optString("body"));
                if (!m.find()) { TouchService.log(app, "update: no version info on GitHub"); return; }
                int latest = Integer.parseInt(m.group(1));
                int mine = app.getPackageManager().getPackageInfo(app.getPackageName(), 0).versionCode;
                if (latest <= mine) { if (manual) TouchService.log(app, "update: already newest (v" + mine + ")"); return; }
                if (Build.VERSION.SDK_INT >= 26 && !app.getPackageManager().canRequestPackageInstalls()) {
                    TouchService.log(app, "update: allow TV Touch to install apps first");
                    if (manual) app.startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                            Uri.parse("package:" + app.getPackageName())).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                    return;
                }
                String url = r.getJSONArray("assets").getJSONObject(0).getString("browser_download_url");
                TouchService.log(app, "update: downloading v" + latest);
                PackageInstaller pi = app.getPackageManager().getPackageInstaller();
                PackageInstaller.SessionParams p = new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
                if (Build.VERSION.SDK_INT >= 31) p.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED);
                int id = pi.createSession(p);
                try (PackageInstaller.Session s = pi.openSession(id)) {
                    byte[] apk = get(url);
                    try (OutputStream out = s.openWrite("tvtouch.apk", 0, apk.length)) { out.write(apk); s.fsync(out); }
                    PendingIntent done = PendingIntent.getBroadcast(app, 0, new Intent(app, Updater.class),
                            PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 31 ? PendingIntent.FLAG_MUTABLE : 0));
                    s.commit(done.getIntentSender());
                }
            } catch (Exception e) {
                TouchService.log(app, "update failed: " + e);
            }
        }).start();
    }

    /** Called by Android with the install result. */
    @Override public void onReceive(Context c, Intent i) {
        int status = i.getIntExtra(PackageInstaller.EXTRA_STATUS, -999);
        if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {  // first self-update: Android asks once
            Intent confirm = i.getParcelableExtra(Intent.EXTRA_INTENT);
            if (confirm != null) c.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } else {
            TouchService.log(c, "update: " + (status == PackageInstaller.STATUS_SUCCESS ? "installed" : "failed " + status + " " + i.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)));
        }
    }

    private static byte[] get(String url) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(15000);
        c.setReadTimeout(60000);
        c.setRequestProperty("User-Agent", "TVTouch");
        if (c.getResponseCode() != 200) throw new Exception("HTTP " + c.getResponseCode() + " for " + url);
        try (InputStream in = c.getInputStream()) {
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            byte[] buf = new byte[16384];
            int n;
            while ((n = in.read(buf)) > 0) b.write(buf, 0, n);
            return b.toByteArray();
        }
    }
}
