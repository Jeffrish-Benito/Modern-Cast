package com.moderncast.tv;

import android.content.Context;
import android.graphics.*;
import android.os.SystemClock;
import android.view.View;

/** Slowly drifting light behind the waiting screen. Kept cheap: two gradients at 15 fps. */
class Ambient extends View {
    private final Paint a = new Paint(), b = new Paint();
    private int accent = 0xFF8B7CFF;
    private final Paint base = new Paint();

    Ambient(Context c) { super(c); }

    void setAccent(int color) {
        accent = color;
        shaders(getWidth(), getHeight());
        invalidate();
    }

    @Override protected void onSizeChanged(int w, int h, int ow, int oh) { shaders(w, h); }

    private void shaders(int w, int h) {
        if (w == 0) return;
        base.setShader(new LinearGradient(0, 0, w, h, new int[] { 0xFF1B1D33, 0xFF101118, 0xFF2A1E3D },
                new float[] { 0, .55f, 1 }, Shader.TileMode.CLAMP));
        a.setShader(new RadialGradient(0, 0, w * .55f, (accent & 0xFFFFFF) | 0x3D000000, accent & 0xFFFFFF,
                Shader.TileMode.CLAMP));
        b.setShader(new RadialGradient(0, 0, w * .45f, 0x33B05CE6, 0x00B05CE6, Shader.TileMode.CLAMP));
    }

    @Override protected void onDraw(Canvas c) {
        int w = getWidth(), h = getHeight();
        double t = SystemClock.uptimeMillis() / 6000.0;
        c.drawRect(0, 0, w, h, base);
        orb(c, a, w * (.18f + .08f * (float) Math.sin(t)), h * (.15f + .1f * (float) Math.cos(t)), w * .55f);
        orb(c, b, w * (.85f + .08f * (float) Math.cos(t * .8)), h * (.9f + .1f * (float) Math.sin(t * .8)), w * .45f);
        if (isShown()) postInvalidateDelayed(66);
    }

    private static void orb(Canvas c, Paint p, float x, float y, float r) {
        c.save();
        c.translate(x, y);
        c.drawCircle(0, 0, r, p);
        c.restore();
    }
}
