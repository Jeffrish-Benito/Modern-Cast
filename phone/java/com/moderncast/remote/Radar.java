package com.moderncast.remote;

import android.content.Context;
import android.graphics.*;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;
import com.moderncast.common.Ui;
import java.util.*;

/** An always-sweeping radar. TVs appear on it and can be tapped. */
class Radar extends View {
    interface Pick { void picked(String ip, String name); }

    boolean done;
    String selected = "";
    Pick pick;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final int accent;
    private final Ui.Icon tv, check, centre;
    private final LinkedHashMap<String, String> tvs = new LinkedHashMap<String, String>();
    private final Map<String, Long> born = new HashMap<String, Long>();
    private SweepGradient sweep;
    private static final float[][] SPOTS = { { -35, .62f }, { 145, .68f }, { 40, .72f }, { -140, .66f }, { 95, .7f } };

    Radar(Context c, int accent) {
        super(c);
        this.accent = accent;
        tv = new Ui.Icon(c, "tv", Color.WHITE, 26);
        check = new Ui.Icon(c, "check", Color.WHITE, 40);
        centre = new Ui.Icon(c, "cast", Color.WHITE, 28);
        setContentDescription("Searching for TVs");
    }

    void show(Map<String, String> found) {
        for (String ip : found.keySet()) if (!born.containsKey(ip)) {
            born.put(ip, SystemClock.uptimeMillis());
            performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS);
        }
        born.keySet().retainAll(found.keySet());
        tvs.clear();
        tvs.putAll(found);
        if (!tvs.containsKey(selected)) selected = "";
        setContentDescription(tvs.isEmpty() ? "Searching for TVs" : "Found " + tvs.values() + ". Tap to choose.");
    }

    private PointF spot(int i, float r) {
        double a = Math.toRadians(SPOTS[i][0]);
        return new PointF(getWidth() / 2f + (float) Math.cos(a) * r * SPOTS[i][1],
                getHeight() / 2f + (float) Math.sin(a) * r * SPOTS[i][1]);
    }

    private float radius() { return Math.min(getWidth() / 2f, getHeight() / 2f) - Ui.dp(getContext(), 8); }

    @Override public boolean onTouchEvent(MotionEvent e) {
        if (done) return false;
        if (e.getAction() == MotionEvent.ACTION_UP) {
            int i = 0;
            for (Map.Entry<String, String> t : tvs.entrySet()) {
                if (i >= SPOTS.length) break;
                PointF s = spot(i++, radius());
                if (Math.hypot(e.getX() - s.x, e.getY() - s.y) < Ui.dp(getContext(), 44)) {
                    selected = t.getKey();
                    performClick();
                    if (pick != null) pick.picked(t.getKey(), t.getValue());
                }
            }
        }
        return true;
    }

    @Override public boolean performClick() { return super.performClick(); }

    private void icon(Canvas c, Ui.Icon i, float x, float y) {
        c.save();
        c.translate(x - i.getIntrinsicWidth() / 2f, y - i.getIntrinsicHeight() / 2f);
        i.draw(c);
        c.restore();
    }

    @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
        sweep = new SweepGradient(w / 2f, h / 2f, new int[] { accent & 0xFFFFFF, accent & 0xFFFFFF,
                (accent & 0xFFFFFF) | 0x88000000 }, new float[] { 0, .7f, 1 });
    }

    @Override protected void onDraw(Canvas c) {
        float x = getWidth() / 2f, y = getHeight() / 2f, r = radius();
        long now = SystemClock.uptimeMillis();
        int color = done ? Ui.GOOD : accent;
        p.setShader(null);
        p.setAlpha(255);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(Ui.dp(getContext(), 1));
        for (int i = 1; i <= 3; i++) {
            p.setColor((color & 0xFFFFFF) | 0x55000000);
            c.drawCircle(x, y, r * i / 3f, p);
        }
        p.setStyle(Paint.Style.FILL);
        if (!done) {
            c.save();
            c.rotate(now % 3000 * .12f, x, y);
            p.setColor(Color.BLACK);
            p.setShader(sweep);
            c.drawCircle(x, y, r, p);
            p.setShader(null);
            c.restore();
        }
        p.setColor(color);
        c.drawCircle(x, y, r * .2f, p);
        icon(c, done ? check : centre, x, y);
        int i = 0;
        for (Map.Entry<String, String> t : tvs.entrySet()) {
            if (done || i >= SPOTS.length) break;
            PointF s = spot(i++, r);
            Long b = born.get(t.getKey());
            float grow = b == null ? 1 : Math.min(1f, (now - b) / 350f);
            float size = Ui.dp(getContext(), 27) * grow;
            boolean on = t.getKey().equals(selected);
            if (on) {
                p.setColor((Ui.GOOD & 0xFFFFFF) | 0x55000000);
                c.drawCircle(s.x, s.y, size * 1.4f, p);
            }
            p.setColor(on ? Ui.shade(Ui.GOOD, .75f) : Ui.RAISED);
            c.drawCircle(s.x, s.y, size, p);
            if (grow == 1) icon(c, tv, s.x, s.y);
            p.setColor(Ui.TEXT);
            p.setTextSize(Ui.dp(getContext(), 12));
            p.setTextAlign(Paint.Align.CENTER);
            c.drawText(t.getValue(), s.x, s.y + size + Ui.dp(getContext(), 16), p);
        }
        if (isShown()) postInvalidateDelayed(done ? 200 : 32);
    }
}
