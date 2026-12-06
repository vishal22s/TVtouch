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

    /** Receives human-readable progress for the setup screen. May be called from a background thread. */
    interface Status { void show(String msg); }

    static void check(Context c, boolean manual) { check(c, manual, null); }

    static void check(Context c, boolean manual, Status status) {
        Context app = c.getApplicationContext();
        Status st = status != null ? status : msg -> { };
        st.show("Checking for updates…");
        new Thread(() -> {
            try {
                JSONObject r = new JSONObject(new String(get(RELEASE), "UTF-8"));
                Matcher m = Pattern.compile("versionCode=(\\d+)").matcher(r.optString("body"));
                if (!m.find()) { TouchService.log(app, "update: no version info on GitHub"); st.show("Couldn't read the latest version from GitHub."); return; }
                int latest = Integer.parseInt(m.group(1));
                Matcher n = Pattern.compile("versionName=([0-9][0-9.]*[0-9])").matcher(r.optString("body"));
                String latestName = n.find() ? n.group(1) : "build " + latest;
                android.content.pm.PackageInfo pkg = app.getPackageManager().getPackageInfo(app.getPackageName(), 0);
                if (latest <= pkg.versionCode) {
                    if (manual) TouchService.log(app, "update: already newest (v" + pkg.versionName + ")");
                    st.show("✅ Up to date: v" + pkg.versionName + " is the latest version.");
                    return;
                }
                if (Build.VERSION.SDK_INT >= 26 && !app.getPackageManager().canRequestPackageInstalls()) {
                    TouchService.log(app, "update: allow TV Touch to install apps first");
                    st.show("⚠️ New version v" + latestName + " found, but TV Touch needs permission to install apps.\nTurn on \"TV Touch\" in the screen that opens, then press Check again.");
                    if (manual) app.startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                            Uri.parse("package:" + app.getPackageName())).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                    return;
                }
                String url = r.getJSONArray("assets").getJSONObject(0).getString("browser_download_url");
                TouchService.log(app, "update: downloading v" + latestName);
                st.show("⬇️ New version v" + latestName + " found, downloading…");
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
                    st.show("📦 Installing v" + latestName + "… If the TV asks, press Update. The app restarts by itself.");
                }
            } catch (Exception e) {
                TouchService.log(app, "update failed: " + e);
                st.show("❌ Couldn't check for updates: " + (e instanceof java.io.IOException ? "no internet or GitHub unreachable" : e.getMessage()));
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
