package com.vishal22s.tvtouch;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.os.SystemClock;
import android.view.View;

/** Transparent full-screen layer: the finger cursor, gesture labels, and the white calibration screen. */
public class CursorView extends View {

    private float x = -1, y = -1, p;
    private int t = -1;
    private long flashUntil, labelUntil;
    private String label, banner = "";
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);

    public CursorView(Context c) {
        super(c);
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeCap(Paint.Cap.ROUND);
        text.setColor(Color.WHITE);
        text.setTextAlign(Paint.Align.CENTER);
        text.setShadowLayer(6, 0, 0, Color.BLACK);
    }

    void set(float x, float y, float p, int t) {
        if (x == this.x && y == this.y && p == this.p && t == this.t) return;
        this.x = x; this.y = y; this.p = p; this.t = t;
        invalidate();
    }

    void flash() {
        flashUntil = SystemClock.uptimeMillis() + 300;
        invalidate();
        postDelayed(this::invalidate, 320);
    }

    void message(String text) {
        if (text.equals(banner)) return;
        banner = text;
        invalidate();
    }

    /** Shows a short gesture name (like "◀ Back") at the bottom of the TV for a moment. */
    void label(String msg) {
        label = msg;
        labelUntil = SystemClock.uptimeMillis() + 900;
        invalidate();
        postDelayed(this::invalidate, 920);
    }

    @Override protected void onDraw(Canvas c) {
        float w = getWidth(), h = getHeight(), u = h / 1080f;  // scale with screen size
        if (t == 9) {  // calibration: plain white screen so its edges are easy to see in the camera
            c.drawColor(Color.WHITE);
            return;
        }
        if (x >= 0) {
            float cx = x * w, cy = y * h;
            boolean flashing = SystemClock.uptimeMillis() < flashUntil;
            fill.setColor(flashing ? 0xFF4CAF50 : t == -3 ? 0xFF00E676 : 0xDDFFFFFF);  // green = pinching
            c.drawCircle(cx, cy, (flashing ? 28 : 16) * u, fill);
            stroke.setColor(0xFF000000);
            stroke.setStrokeWidth(3 * u);
            c.drawCircle(cx, cy, 16 * u, stroke);
            if (t < 0) ring(c, cx, cy, 40 * u, 0xFF2196F3, u);
        }
        drawLabel(c, w, h, u);
        if (!banner.isEmpty()) {
            String[] lines = banner.split("\n");
            text.setTextSize(44 * u);
            float lh = 62 * u;
            fill.setColor(0xDD000000);
            c.drawRoundRect(new RectF(w * .06f, 30 * u, w * .94f, 30 * u + lh * lines.length + 40 * u), 30 * u, 30 * u, fill);
            for (int i = 0; i < lines.length; i++) c.drawText(lines[i], w / 2, 30 * u + 20 * u + lh * (i + 1) - 14 * u, text);
        }
    }

    private void drawLabel(Canvas c, float w, float h, float u) {
        if (label == null || SystemClock.uptimeMillis() >= labelUntil) return;
        text.setTextSize(56 * u);
        float tw = text.measureText(label) / 2 + 40 * u;
        fill.setColor(0xCC000000);
        c.drawRoundRect(new RectF(w / 2 - tw, h * .82f - 70 * u, w / 2 + tw, h * .82f + 30 * u), 30 * u, 30 * u, fill);
        c.drawText(label, w / 2, h * .82f, text);
    }

    private void ring(Canvas c, float cx, float cy, float r, int color, float u) {
        if (p <= 0) return;
        stroke.setColor(color);
        stroke.setStrokeWidth(10 * u);
        c.drawArc(new RectF(cx - r, cy - r, cx + r, cy + r), -90, 360 * Math.min(1, p), false, stroke);
    }
}
