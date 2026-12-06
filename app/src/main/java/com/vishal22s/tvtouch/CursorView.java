package com.vishal22s.tvtouch;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.os.SystemClock;
import android.view.View;

/** Transparent full-screen layer: the finger cursor with its 2-second fill ring, and the calibration targets. */
public class CursorView extends View {
    // Must match TARGETS in index.html.
    static final float[][] TARGETS = {{.1f, .1f}, {.9f, .1f}, {.9f, .9f}, {.1f, .9f}};

    // Remote-control bar on the right edge. Must match TOOL_X / TOOL_Y0 / TOOL_Y1 in index.html.
    static final float TOOL_X = .92f, TOOL_Y0 = .1f, TOOL_Y1 = .9f;
    static final String[] TOOL = {"▲", "▼", "◀", "▶", "OK", "Back", "Home"};

    /** Which control-bar button is at (x, y), or -1. */
    static int toolAt(float x, float y) {
        if (x < TOOL_X || y < TOOL_Y0 || y >= TOOL_Y1) return -1;
        return (int) ((y - TOOL_Y0) / (TOOL_Y1 - TOOL_Y0) * TOOL.length);
    }

    private float x = -1, y = -1, p;
    private int t = -1;
    private long flashUntil;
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

    @Override protected void onDraw(Canvas c) {
        float w = getWidth(), h = getHeight(), u = h / 1080f;  // scale with screen size
        if (t == 8 || t == 9) {  // auto-zoom: iPad compares a black and a white frame to find the TV
            c.drawColor(t == 9 ? Color.WHITE : Color.BLACK);
            return;
        }
        if (t >= 0 && t < 4) {
            float cx = TARGETS[t][0] * w, cy = TARGETS[t][1] * h;
            c.drawColor(0x88000000);
            fill.setColor(0xFFE53935);
            c.drawCircle(cx, cy, 40 * u, fill);
            stroke.setColor(Color.WHITE);
            stroke.setStrokeWidth(5 * u);
            c.drawLine(cx - 60 * u, cy, cx + 60 * u, cy, stroke);
            c.drawLine(cx, cy - 60 * u, cx, cy + 60 * u, stroke);
            ring(c, cx, cy, 75 * u, 0xFF4CAF50, u);
            text.setTextSize(44 * u);
            c.drawText("Calibration " + (t + 1) + " of 4: touch the red dot and hold still", w / 2, h / 2, text);
        }
        if (x >= 0 && t < 0) {  // control bar shows while your hand is tracked
            int hover = toolAt(x, y);
            float bh = (TOOL_Y1 - TOOL_Y0) * h / TOOL.length, left = TOOL_X * w;
            text.setTextSize(Math.min(bh * 0.38f, 34 * u));
            for (int i = 0; i < TOOL.length; i++) {
                float top = TOOL_Y0 * h + i * bh;
                fill.setColor(i == hover ? 0xEE1E88E5 : 0xAA000000);
                c.drawRoundRect(new RectF(left + 4 * u, top + 3 * u, w - 6 * u, top + bh - 3 * u), 14 * u, 14 * u, fill);
                c.drawText(TOOL[i], (left + w) / 2, top + bh / 2 + text.getTextSize() / 3, text);
            }
        }
        if (x >= 0) {
            float cx = x * w, cy = y * h;
            boolean flashing = SystemClock.uptimeMillis() < flashUntil;
            fill.setColor(flashing ? 0xFF4CAF50 : t == -3 ? 0xFF00E676 : 0xDDFFFFFF);  // green = armed, lift to tap
            c.drawCircle(cx, cy, (flashing ? 28 : 16) * u, fill);
            stroke.setColor(0xFF000000);
            stroke.setStrokeWidth(3 * u);
            c.drawCircle(cx, cy, 16 * u, stroke);
            if (t < 0) ring(c, cx, cy, 40 * u, 0xFF2196F3, u);
        }
    }

    private void ring(Canvas c, float cx, float cy, float r, int color, float u) {
        if (p <= 0) return;
        stroke.setColor(color);
        stroke.setStrokeWidth(10 * u);
        c.drawArc(new RectF(cx - r, cy - r, cx + r, cy + r), -90, 360 * Math.min(1, p), false, stroke);
    }
}
