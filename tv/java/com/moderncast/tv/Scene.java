package com.moderncast.tv;

import android.content.Context;
import android.graphics.*;
import android.os.SystemClock;
import android.view.View;
import com.moderncast.common.Ui;

/** The cinema illustration: a glowing screen with a floating play button and blinking lights. */
class Scene extends View {
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF();
    private final Path play = new Path();
    private int accent = 0xFF8B7CFF, shadedFor = -1;
    private Shader glowShader, screenShader;

    Scene(Context c) { super(c); }

    void setAccent(int c) { accent = c; shadedFor = -1; invalidate(); }

    private void round(Canvas c, float l, float t, float w, float h, float radius) {
        r.set(l, t, l + w, t + h);
        c.drawRoundRect(r, radius, radius, p);
    }

    @Override protected void onSizeChanged(int w, int h, int ow, int oh) { shadedFor = -1; }

    @Override protected void onDraw(Canvas c) {
        float w = getWidth(), h = getHeight();
        if (w == 0 || h == 0) return;
        float d = w / 440f; // one TV "dp" of this picture
        float t = (float) (1 - Math.cos(Math.PI * SystemClock.uptimeMillis() / 2600.0)) / 2;
        if (shadedFor != accent) {
            shadedFor = accent;
            glowShader = new RadialGradient(w / 2, h / 2, w * .55f, (accent & 0xFFFFFF) | 0x80000000,
                    accent & 0xFFFFFF, Shader.TileMode.CLAMP);
            screenShader = new LinearGradient(w * .11f, h * .18f, w * .89f, h * .68f, accent, 0xFF171533,
                    Shader.TileMode.CLAMP);
        }
        p.setColor(0xFF000000);
        p.setShader(glowShader);
        p.setAlpha((int) (180 + 75 * t));
        c.save(); // flattened to an oval, so the light fades out before the edges
        c.scale(1, h / (w * 1.1f), w / 2, h / 2);
        c.drawCircle(w / 2, h / 2, w * .55f, p);
        c.restore();
        p.setShader(null);
        p.setColor(0xFF2A2842);
        round(c, w * .08f, h * .14f, w * .84f, h * .58f, 18 * d);
        p.setColor(0xFF000000);
        p.setShader(screenShader);
        round(c, w * .11f, h * .18f, w * .78f, h * .50f, 12 * d);
        p.setShader(null);
        p.setColor(0xFF4A4866);
        round(c, w * .38f, h * .76f, w * .24f, h * .03f, 6 * d);
        for (int i = 0; i < 7; i++) {
            float a = i % 2 == 0 ? .3f + .7f * t : 1f - .7f * t;
            p.setColor((accent & 0xFFFFFF) | (int) (a * 255) << 24);
            c.drawCircle(w * (.2f + i * .1f), h * .88f, 3.5f * d, p);
        }
        float x = w / 2, y = h / 2 + (-18 + 8 * t) * d;
        p.setColor(0xF2FFFFFF);
        c.drawCircle(x, y, 44 * d, p);
        play.rewind();
        play.moveTo(x - 12 * d, y - 20 * d);
        play.lineTo(x + 23 * d, y);
        play.lineTo(x - 12 * d, y + 20 * d);
        play.close();
        p.setColor(Ui.shade(accent, .7f));
        c.drawPath(play, p);
        if (isShown()) postInvalidateDelayed(40);
    }
}
