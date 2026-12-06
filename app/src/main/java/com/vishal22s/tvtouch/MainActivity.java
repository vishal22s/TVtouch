package com.vishal22s.tvtouch;

import android.app.Activity;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.Gravity;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.util.Collections;

/** Setup screen: tells you to switch the service on and which address to open on the iPad. */
public class MainActivity extends Activity {
    private TextView info, status;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(Gravity.CENTER_HORIZONTAL);
        root.setPadding(80, 60, 80, 60);
        info = new TextView(this);
        info.setTextSize(24);
        info.setLineSpacing(0, 1.3f);
        Button open = new Button(this);
        open.setText("Open Accessibility settings");
        open.setTextSize(22);
        open.setOnClickListener(v -> startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)));
        Button update = new Button(this);
        update.setText("Check for updates");
        update.setTextSize(22);
        update.setOnClickListener(v -> Updater.check(this, true, this::showStatus));
        status = new TextView(this);
        status.setTextSize(22);
        status.setPadding(0, 16, 0, 24);
        root.addView(open);    // buttons first: the log below can get long
        root.addView(update);
        root.addView(status);
        root.addView(info);
        android.widget.ScrollView scroll = new android.widget.ScrollView(this);
        scroll.addView(root);
        setContentView(scroll);
        open.requestFocus();
    }

    @Override protected void onResume() {
        super.onResume();
        Updater.check(this, false, this::showStatus);  // opening the app is enough to get the newest version
        String ip = ip();
        if (Build.VERSION.SDK_INT < 24) {
            info.setText("This TV runs Android " + Build.VERSION.RELEASE + ".\n\nTapping the screen needs Android 7.0 or newer, so TV Touch can't tap on this TV.");
            return;
        }
        String v = "";
        try { v = " v" + getPackageManager().getPackageInfo(getPackageName(), 0).versionName; } catch (Exception ignored) { }
        info.setText(TouchService.running
                ? "TV Touch" + v + " is ON ✅  (Android " + Build.VERSION.RELEASE + ")\n\nOn your iPad, open Safari and go to:\n\nhttps://" + ip + ":" + TouchService.port
                  + "\n\nSafari will warn that the connection is not private.\nTap Show Details → visit this website → Visit Website."
                : "TV Touch is OFF\n\nPress the button below, choose \"TV Touch\" and turn it on.\nThen come back to this screen.");
        String log = getSharedPreferences("tvtouch", MODE_PRIVATE).getString("log", "");
        if (!log.isEmpty()) info.append("\n\nService log (newest first):\n" + log);
        String err = getSharedPreferences("tvtouch", MODE_PRIVATE).getString("error", null);
        if (err != null) {
            info.setTextSize(TouchService.running ? 24 : 16);
            info.append("\n\nLast error (send a photo of this):\n" + err.substring(0, Math.min(700, err.length())));
        }
    }

    private void showStatus(String msg) {
        runOnUiThread(() -> {
            String v = "?";
            try { v = getPackageManager().getPackageInfo(getPackageName(), 0).versionName; } catch (Exception ignored) { }
            status.setText("Installed: v" + v + "\n" + msg);
        });
    }

    private static String ip() {
        try {
            for (NetworkInterface n : Collections.list(NetworkInterface.getNetworkInterfaces()))
                for (InetAddress a : Collections.list(n.getInetAddresses()))
                    if (a instanceof Inet4Address && !a.isLoopbackAddress() && a.isSiteLocalAddress()) return a.getHostAddress();
        } catch (Exception ignored) { }
        return "<TV IP address: Settings → Network>";
    }
}
