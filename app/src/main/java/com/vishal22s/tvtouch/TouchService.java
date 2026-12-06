package com.vishal22s.tvtouch;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.PixelFormat;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.DisplayMetrics;
import android.util.Log;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.security.KeyFactory;
import java.security.PrivateKey;
import java.security.cert.Certificate;
import java.security.cert.CertificateFactory;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.KeyStore;

import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLServerSocket;

/** Runs while enabled in Accessibility settings: draws the cursor over every app and performs taps. */
public class TouchService extends AccessibilityService implements Server.Handler {
    // Some TVs already use 8443 for a built-in service, so try a few.
    static final int[] PORTS = {8443, 9443, 18443, 28443, 38443};
    static volatile int port = PORTS[0];
    static volatile boolean running;

    private final Handler main = new Handler(Looper.getMainLooper());
    private WindowManager wm;
    private CursorView cursor;
    private SSLServerSocket socket;
    private volatile long lastUpdate;

    // Hide the cursor if the iPad stops sending (closed, asleep, out of Wi-Fi).
    private final Runnable watchdog = new Runnable() {
        @Override public void run() {
            if (SystemClock.uptimeMillis() - lastUpdate > 1500 && cursor != null) { cursor.set(-1, -1, 0, -1); cursor.message(""); }
            main.postDelayed(this, 500);
        }
    };

    /** Keeps the last few service events, shown on the app screen, to see when Android stops the service. */
    static void log(android.content.Context c, String event) {
        android.content.SharedPreferences sp = c.getSharedPreferences("tvtouch", MODE_PRIVATE);
        String line = new java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US).format(new java.util.Date()) + "  " + event;
        String[] old = sp.getString("log", "").split("\n");
        StringBuilder b = new StringBuilder(line);
        for (int i = 0; i < Math.min(9, old.length); i++) if (!old[i].isEmpty()) b.append('\n').append(old[i]);
        sp.edit().putString("log", b.toString()).commit();
    }

    @Override public void onCreate() { super.onCreate(); log(this, "service created"); }
    @Override public boolean onUnbind(android.content.Intent i) { log(this, "Android unbound the service"); return super.onUnbind(i); }

    // Check GitHub for a newer version 1 minute after start, then every 6 hours.
    private final Runnable updateCheck = new Runnable() {
        @Override public void run() {
            Updater.check(TouchService.this, false);
            main.postDelayed(this, 6 * 60 * 60 * 1000L);
        }
    };

    @Override protected void onServiceConnected() {
        log(this, "service connected (switched on OK)");
        main.postDelayed(updateCheck, 60 * 1000L);
        Thread.UncaughtExceptionHandler prev = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((t, e) -> {
            saveError(e);
            if (prev != null) prev.uncaughtException(t, e);
        });
        getSharedPreferences("tvtouch", MODE_PRIVATE).edit().remove("error").commit();  // fresh start, old error no longer relevant
        try {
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
        } catch (Throwable e) {  // keep the service alive and report instead of crashing
            saveError(e);
            cursor = null;
        }
        new Thread(() -> {
            try {
                SSLContext ctx = sslContext();
                for (int p : PORTS) {
                    try { socket = (SSLServerSocket) ctx.getServerSocketFactory().createServerSocket(p); port = p; break; }
                    catch (java.net.BindException busy) { log(this, "port " + p + " busy, trying next"); }
                }
                if (socket == null) throw new java.io.IOException("all ports busy");
                running = true;
                log(this, "server started on port " + port);
                new Server(socket, readAsset("index.html"), this).run();
            } catch (Throwable e) {
                saveError(e);
            }
            running = false;
        }).start();
    }

    /** TLS from a plain DER key + certificate: works on every Android version, unlike PKCS12 files. */
    private SSLContext sslContext() throws Exception {
        PrivateKey key = KeyFactory.getInstance("RSA").generatePrivate(new PKCS8EncodedKeySpec(readRaw(R.raw.key)));
        Certificate cert = CertificateFactory.getInstance("X.509").generateCertificate(new ByteArrayInputStream(readRaw(R.raw.cert)));
        KeyStore ks = KeyStore.getInstance(KeyStore.getDefaultType());
        ks.load(null, null);
        ks.setKeyEntry("tvtouch", key, new char[0], new Certificate[]{cert});
        KeyManagerFactory kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
        kmf.init(ks, new char[0]);
        SSLContext ctx = SSLContext.getInstance("TLS");
        ctx.init(kmf.getKeyManagers(), null, null);
        return ctx;
    }

    private void saveError(Throwable e) {
        Log.e("TVTouch", "error", e);
        StringWriter w = new StringWriter();
        e.printStackTrace(new PrintWriter(w));
        getSharedPreferences("tvtouch", MODE_PRIVATE).edit().putString("error", w.toString()).commit();
    }

    private byte[] readRaw(int id) throws Exception {
        try (InputStream in = getResources().openRawResource(id)) { return readAll(in); }
    }

    private byte[] readAsset(String name) throws Exception {
        try (InputStream in = getAssets().open(name)) { return readAll(in); }
    }

    private static byte[] readAll(InputStream in) throws Exception {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) b.write(buf, 0, n);
        return b.toByteArray();
    }

    @Override public void state(float x, float y, float p, int t) {
        lastUpdate = SystemClock.uptimeMillis();
        main.post(() -> { if (cursor != null) cursor.set(x, y, p, t); });
    }

    @Override public void tap(float x, float y) {
        lastUpdate = SystemClock.uptimeMillis();
        main.post(() -> {
            DisplayMetrics dm = new DisplayMetrics();
            wm.getDefaultDisplay().getRealMetrics(dm);
            int px = (int) Math.min(x * dm.widthPixels, dm.widthPixels - 1), py = (int) Math.min(y * dm.heightPixels, dm.heightPixels - 1);
            if (cursor != null) cursor.flash();
            // TV apps (home screen, most launchers) ignore touch, so press the button under the finger like the remote's OK does.
            if (clickNodeAt(px, py)) return;
            if (Build.VERSION.SDK_INT < 24) return;  // gestures need Android 7.0+
            Path path = new Path();
            path.moveTo(px, py);
            dispatchGesture(new GestureDescription.Builder()
                    .addStroke(new GestureDescription.StrokeDescription(path, 0, 60)).build(), null, null);
        });
    }

    @Override public void message(String text) {
        lastUpdate = SystemClock.uptimeMillis();
        main.post(() -> { if (cursor != null) cursor.message(text); });
    }

    @Override public boolean key(String a) {
        int action;
        String label;
        switch (a) {  // D-pad global actions exist from Android 13 (API 33)
            case "back": action = GLOBAL_ACTION_BACK; label = "◀  Back"; break;
            case "home": action = GLOBAL_ACTION_HOME; label = "⌂  Home"; break;
            case "up": action = 16; label = "▲"; break;
            case "down": action = 17; label = "▼"; break;
            case "left": action = 18; label = "◀"; break;
            case "right": action = 19; label = "▶"; break;
            case "volup": case "voldown": action = 0; label = a.equals("volup") ? "🔊  Volume +" : "🔉  Volume −"; break;
            default: return false;
        }
        lastUpdate = SystemClock.uptimeMillis();
        main.post(() -> {
            boolean ok;
            if (action == 0) {
                ((android.media.AudioManager) getSystemService(AUDIO_SERVICE)).adjustStreamVolume(android.media.AudioManager.STREAM_MUSIC,
                        a.equals("volup") ? android.media.AudioManager.ADJUST_RAISE : android.media.AudioManager.ADJUST_LOWER,
                        android.media.AudioManager.FLAG_SHOW_UI);
                ok = true;
            } else ok = performGlobalAction(action);
            if (cursor != null) cursor.label(ok ? label : label + " (not supported)");
            log(this, "gesture " + a + (ok ? " OK" : " refused"));
        });
        return true;
    }

    private boolean clickNodeAt(int x, int y) {
        try {
            for (android.view.accessibility.AccessibilityWindowInfo w : getWindows()) {  // top-most window first
                AccessibilityNodeInfo root = w.getRoot();
                if (root == null) continue;
                AccessibilityNodeInfo n = deepestAt(root, x, y);
                while (n != null && !n.isClickable()) n = n.getParent();
                if (n == null) continue;
                n.performAction(AccessibilityNodeInfo.ACTION_FOCUS);
                boolean ok = n.performAction(AccessibilityNodeInfo.ACTION_CLICK);
                log(this, "click " + x + "," + y + " -> " + n.getClassName() + " " + (ok ? "OK" : "refused"));
                if (ok) return true;
            }
        } catch (RuntimeException e) {
            saveError(e);
        }
        return false;
    }

    private static AccessibilityNodeInfo deepestAt(AccessibilityNodeInfo node, int x, int y) {
        Rect r = new Rect();
        node.getBoundsInScreen(r);
        if (!r.contains(x, y) || !node.isVisibleToUser()) return null;
        for (int i = node.getChildCount() - 1; i >= 0; i--) {  // last child is drawn on top
            AccessibilityNodeInfo c = node.getChild(i);
            if (c == null) continue;
            AccessibilityNodeInfo hit = deepestAt(c, x, y);
            if (hit != null) return hit;
        }
        return node;
    }

    @Override public void onAccessibilityEvent(AccessibilityEvent event) { }
    @Override public void onInterrupt() { }

    @Override public void onDestroy() {
        log(this, "service destroyed");
        running = false;
        main.removeCallbacksAndMessages(null);
        try { if (socket != null) socket.close(); } catch (Exception ignored) { }
        try { if (cursor != null) wm.removeView(cursor); } catch (Exception ignored) { }
        super.onDestroy();
    }
}
