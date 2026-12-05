package com.vishal22s.tvtouch;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.DisplayMetrics;
import android.util.Log;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.security.KeyStore;

import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLServerSocket;

/** Runs while enabled in Accessibility settings: draws the cursor over every app and performs taps. */
public class TouchService extends AccessibilityService implements Server.Handler {
    static final int PORT = 8443;
    static volatile boolean running;

    private final Handler main = new Handler(Looper.getMainLooper());
    private WindowManager wm;
    private CursorView cursor;
    private SSLServerSocket socket;
    private volatile long lastUpdate;

    // Hide the cursor if the iPad stops sending (closed, asleep, out of Wi-Fi).
    private final Runnable watchdog = new Runnable() {
        @Override public void run() {
            if (SystemClock.uptimeMillis() - lastUpdate > 1500) cursor.set(-1, -1, 0, -1);
            main.postDelayed(this, 500);
        }
    };

    @Override protected void onServiceConnected() {
        wm = (WindowManager) getSystemService(WINDOW_SERVICE);
        cursor = new CursorView(this);
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT);
        wm.addView(cursor, lp);
        main.post(watchdog);
        new Thread(() -> {
            try {
                KeyStore ks = KeyStore.getInstance("PKCS12");
                try (InputStream in = getResources().openRawResource(R.raw.server)) { ks.load(in, "tvtouch".toCharArray()); }
                KeyManagerFactory kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
                kmf.init(ks, "tvtouch".toCharArray());
                SSLContext ctx = SSLContext.getInstance("TLS");
                ctx.init(kmf.getKeyManagers(), null, null);
                socket = (SSLServerSocket) ctx.getServerSocketFactory().createServerSocket(PORT);
                running = true;
                new Server(socket, readAsset("index.html"), this).run();
            } catch (Exception e) {
                Log.e("TVTouch", "server failed", e);
            }
            running = false;
        }).start();
    }

    private byte[] readAsset(String name) throws Exception {
        try (InputStream in = getAssets().open(name)) {
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) b.write(buf, 0, n);
            return b.toByteArray();
        }
    }

    @Override public void state(float x, float y, float p, int t) {
        lastUpdate = SystemClock.uptimeMillis();
        main.post(() -> cursor.set(x, y, p, t));
    }

    @Override public void tap(float x, float y) {
        lastUpdate = SystemClock.uptimeMillis();
        if (Build.VERSION.SDK_INT < 24) return;  // Android can only inject taps from 7.0 on
        main.post(() -> {
            DisplayMetrics dm = new DisplayMetrics();
            wm.getDefaultDisplay().getRealMetrics(dm);
            Path path = new Path();
            path.moveTo(Math.min(x * dm.widthPixels, dm.widthPixels - 1), Math.min(y * dm.heightPixels, dm.heightPixels - 1));
            dispatchGesture(new GestureDescription.Builder()
                    .addStroke(new GestureDescription.StrokeDescription(path, 0, 60)).build(), null, null);
            cursor.flash();
        });
    }

    @Override public void onAccessibilityEvent(AccessibilityEvent event) { }
    @Override public void onInterrupt() { }

    @Override public void onDestroy() {
        running = false;
        main.removeCallbacksAndMessages(null);
        try { if (socket != null) socket.close(); } catch (Exception ignored) { }
        if (cursor != null) wm.removeView(cursor);
        super.onDestroy();
    }
}
