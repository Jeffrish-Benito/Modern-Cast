package com.moderncast.tv;

import android.content.Context;
import android.graphics.*;
import android.os.SystemClock;
import android.view.View;
import com.moderncast.common.Ui;

/** The moving illustration: a little cinema with floating photos, notes and popcorn. */
class Scene extends View {
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Ui.Icon music, photo, video;
    private int accent = 0xFF8B7CFF;

    Scene(Context c) {
        super(c);
        music = new Ui.Icon(c, "music", Color.WHITE, 24);
        photo = new Ui.Icon(c, "photo", Color.WHITE, 24);
        video = new Ui.Icon(c, "video", Color.WHITE, 24);
    }

    void setAccent(int c) { accent = c; invalidate(); }

    private void round(Canvas c, float l, float t, float r, float b, float radius, int color) {
        p.setColor(color);
        c.drawRoundRect(new RectF(l, t, r, b), radius, radius, p);
    }

    private void bubble(Canvas c, Ui.Icon icon, float x, float y, int color) {
        p.setShadowLayer(8, 0, 4, 0x66000000);
        p.setColor(color);
        c.drawCircle(x, y, 19, p);
        p.clearShadowLayer();
        c.save();
        c.translate(x, y);
        float s = 20f / icon.getIntrinsicWidth();
        c.scale(s, s);
        c.translate(-icon.getIntrinsicWidth() / 2f, -icon.getIntrinsicHeight() / 2f);
        icon.draw(c);
        c.restore();
    }

    @Override protected void onDraw(Canvas c) {
        float u = Math.min(getWidth() / 240f, getHeight() / 200f);
        double t = SystemClock.uptimeMillis() / 1000.0;
        c.save();
        c.translate(getWidth() / 2f - 120 * u, getHeight() / 2f - 100 * u);
        c.scale(u, u);
        float bob = (float) Math.sin(t * 1.3) * 4;
        // glow, stand and screen
        p.setColor((accent & 0xFFFFFF) | 0x26000000);
        c.drawCircle(120, 95, 92 + (float) Math.sin(t) * 4, p);
        round(c, 52, 168, 188, 176, 4, 0x40000000);
        round(c, 112, 140, 128, 168, 3, 0xFF3A3760);
        round(c, 30, 45, 210, 148, 14, 0xFF2A2842);
        round(c, 37, 52, 203, 141, 9, Ui.shade(accent, .8f));
        // sky, sun and hills on the screen
        c.save();
        c.clipRect(37, 52, 203, 141);
        p.setColor(0xFFFFD27A);
        c.drawCircle(170, 76, 13, p);
        p.setColor(Ui.shade(accent, .55f));
        c.drawCircle(78, 168, 58, p);
        p.setColor(Ui.shade(accent, .4f));
        c.drawCircle(168, 182, 66, p);
        c.restore();
        // pulsing play button
        float s = 1 + (float) Math.sin(t * 2.4) * .06f;
        p.setColor(0xF2FFFFFF);
        c.drawCircle(120, 96, 19 * s, p);
        Path play = new Path();
        play.moveTo(114, 86);
        play.lineTo(131, 96);
        play.lineTo(114, 106);
        play.close();
        p.setColor(Ui.shade(accent, .7f));
        c.drawPath(play, p);
        // popcorn
        p.setColor(0xFFFFF1C9);
        for (int i = 0; i < 5; i++)
            c.drawCircle(27 + i * 8, 146 - (i % 2) * 5 + (float) Math.sin(t * 3 + i) * 1.5f, 7, p);
        round(c, 23, 148, 63, 178, 6, 0xFFF0647E);
        round(c, 32, 148, 38, 178, 0, 0xFFFFFFFF);
        round(c, 48, 148, 54, 178, 0, 0xFFFFFFFF);
        // floating bubbles
        bubble(c, music, 28, 50 + bob, 0xFFF0647E);
        bubble(c, photo, 214, 40 - bob, 0xFF34B8A6);
        bubble(c, video, 216, 132 + bob, 0xFFE89B3C);
        c.restore();
        if (isShown()) postInvalidateDelayed(40);
    }
}
