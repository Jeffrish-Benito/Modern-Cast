package com.moderncast.common;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.*;
import android.graphics.drawable.*;
import android.view.Gravity;
import android.widget.TextView;

/** Shared look: colours, shapes and hand-drawn icons (no image files, no libraries). */
public class Ui {
    public static final int BG = 0xFF101118, CARD = 0xFF1C1C2C, RAISED = 0xFF2A2842, TEXT = 0xFFF7F6FC,
            MUTED = 0xFFB4B6C8, LINE = 0x14FFFFFF, GOOD = 0xFF34D399, BAD = 0xFFF87171;

    public static int dp(Context c, float v) { return Math.round(v * c.getResources().getDisplayMetrics().density); }

    public static int shade(int color, float f) {
        return Color.rgb(Math.min(255, (int) (Color.red(color) * f)), Math.min(255, (int) (Color.green(color) * f)),
                Math.min(255, (int) (Color.blue(color) * f)));
    }

    public static GradientDrawable box(Context c, int color, float radius) {
        int a = Color.alpha(color);
        int solid = color | 0xFF000000;
        int top = a == 255 ? shade(solid, 1.18f) & 0xFFFFFF | 0xEB000000
                : color & 0xFFFFFF | Math.min(255, a + 14) << 24;
        int bottom = a == 255 ? solid & 0xFFFFFF | 0xD9000000 : color;
        GradientDrawable g = new Shape(new int[] { top, bottom }, dp(c, radius));
        g.setStroke(dp(c, 1), 0x2EFFFFFF);
        return g;
    }

    /** A soft shadow that follows the view's rounded shape. */
    public static void lift(android.view.View v, float dp) { v.setElevation(dp(v.getContext(), dp)); }

    /** Keeps sizes sensible on small or old phones, where everything otherwise looks blown up. */
    public static Context comfortable(Context base) {
        android.content.res.Configuration cfg =
                new android.content.res.Configuration(base.getResources().getConfiguration());
        android.util.DisplayMetrics m = base.getResources().getDisplayMetrics();
        int side = Math.min(m.widthPixels, m.heightPixels);
        cfg.fontScale = Math.min(cfg.fontScale, 1.1f);
        if (side / m.density < 400) cfg.densityDpi = Math.round(side * 160 / 400f);
        return base.createConfigurationContext(cfg);
    }

    public static GradientDrawable glow(Context c, int accent, float radius) {
        return new Shape(new int[] { accent, shade(accent, .55f) }, dp(c, radius));
    }

    /** A rounded fill that remembers its corners, so a press can be clipped to the same outline. */
    public static class Shape extends GradientDrawable {
        final float corner;

        Shape(int[] colors, float corner) {
            super(Orientation.TL_BR, colors);
            this.corner = corner;
            setCornerRadius(corner);
        }
    }

    /** Press highlight that never spills outside the control: circles stay circles. */
    public static Drawable press(Drawable d) {
        float corner = d instanceof Shape ? ((Shape) d).corner : 40;
        GradientDrawable mask = new GradientDrawable();
        mask.setColor(0xFFFFFFFF);
        mask.setCornerRadius(corner);
        return new RippleDrawable(ColorStateList.valueOf(0x40FFFFFF), d, mask);
    }

    public static TextView text(Context c, String s, float sp, int color, boolean bold) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        t.setTypeface(Typeface.create(bold ? "sans-serif-medium" : "sans-serif", Typeface.NORMAL));
        t.setGravity(Gravity.CENTER_VERTICAL);
        return t;
    }

    /** Page background: a soft top-to-bottom fade with a faint light in one corner. */
    public static class Backdrop extends Drawable {
        private final Paint base = new Paint(), light = new Paint(Paint.ANTI_ALIAS_FLAG),
                low = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final int accent;

        public Backdrop(int accent) { this.accent = accent; }

        @Override protected void onBoundsChange(Rect b) {
            base.setShader(new LinearGradient(0, 0, 0, b.height() * .55f, 0xFF1D1B33, BG, Shader.TileMode.CLAMP));
            light.setShader(new RadialGradient(b.width() * .9f, 0, b.width() * .9f,
                    (accent & 0xFFFFFF) | 0x55000000, accent & 0xFFFFFF, Shader.TileMode.CLAMP));
            low.setShader(new RadialGradient(0, b.height() * .72f, b.width() * .8f, 0x30E0569B, 0x00E0569B,
                    Shader.TileMode.CLAMP));
        }

        @Override public void draw(Canvas c) {
            c.drawRect(getBounds(), base);
            c.drawRect(getBounds(), light);
            c.drawRect(getBounds(), low);
        }

        @Override public void setAlpha(int a) { }
        @Override public void setColorFilter(ColorFilter f) { }
        @Override public int getOpacity() { return PixelFormat.OPAQUE; }
    }

    /** A screen with a play button and soft circles. */
    public static class Art extends Drawable {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final int accent;

        public Art(int accent) { this.accent = accent; }

        @Override public void draw(Canvas c) {
            Rect b = getBounds();
            float u = Math.min(b.width() / 120f, b.height() / 90f);
            c.save();
            c.translate(b.exactCenterX() - 60 * u, b.exactCenterY() - 45 * u);
            c.scale(u, u);
            p.setColor(0x1FFFFFFF);
            c.drawCircle(78, 38, 44, p);
            c.drawCircle(34, 62, 22, p);
            p.setColor(0xF2FFFFFF);
            c.drawRoundRect(new RectF(20, 18, 100, 66), 9, 9, p);
            c.drawRoundRect(new RectF(44, 73, 76, 77), 2, 2, p);
            p.setColor(shade(accent, .75f));
            Path t = new Path();
            t.moveTo(51, 30);
            t.lineTo(74, 42);
            t.lineTo(51, 54);
            t.close();
            c.drawPath(t, p);
            c.restore();
        }

        @Override public void setAlpha(int a) { }
        @Override public void setColorFilter(ColorFilter f) { }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }

    /** Icons drawn on a 24 x 24 grid. */
    public static class Icon extends Drawable {
        private final String name;
        private final int size, color;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

        public Icon(Context c, String name, int color, float sizeDp) {
            this.name = name;
            this.color = color;
            size = dp(c, sizeDp);
            setBounds(0, 0, size, size);
        }

        @Override public int getIntrinsicWidth() { return size; }
        @Override public int getIntrinsicHeight() { return size; }
        @Override public void setAlpha(int a) { p.setAlpha(a); }
        @Override public void setColorFilter(ColorFilter f) { p.setColorFilter(f); }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }

        private void fill(Canvas c, float... v) {
            Path path = new Path();
            path.moveTo(v[0], v[1]);
            for (int i = 2; i < v.length; i += 2) path.lineTo(v[i], v[i + 1]);
            path.close();
            p.setStyle(Paint.Style.FILL);
            c.drawPath(path, p);
        }

        private void line(Canvas c, float... v) {
            p.setStyle(Paint.Style.STROKE);
            for (int i = 0; i + 3 < v.length; i += 4) c.drawLine(v[i], v[i + 1], v[i + 2], v[i + 3], p);
        }

        private void rect(Canvas c, float l, float t, float r, float b, boolean solid) {
            p.setStyle(solid ? Paint.Style.FILL : Paint.Style.STROKE);
            c.drawRoundRect(new RectF(l, t, r, b), 2, 2, p);
        }

        private void dot(Canvas c, float x, float y, float r, boolean solid) {
            p.setStyle(solid ? Paint.Style.FILL : Paint.Style.STROKE);
            c.drawCircle(x, y, r, p);
        }

        @Override public void draw(Canvas c) {
            Rect b = getBounds();
            c.save();
            c.translate(b.left, b.top);
            c.scale(b.width() / 24f, b.height() / 24f);
            p.setColor(color);
            p.setStrokeWidth(2);
            p.setStrokeCap(Paint.Cap.ROUND);
            p.setStrokeJoin(Paint.Join.ROUND);
            String n = name;
            if (n.equals("play")) fill(c, 7, 4, 20, 12, 7, 20);
            else if (n.equals("pause")) { rect(c, 6, 4, 10, 20, true); rect(c, 14, 4, 18, 20, true); }
            else if (n.equals("stop")) rect(c, 6, 6, 18, 18, true);
            else if (n.equals("next")) { fill(c, 5, 5, 15, 12, 5, 19); rect(c, 16, 5, 19, 19, true); }
            else if (n.equals("prev")) { fill(c, 19, 5, 9, 12, 19, 19); rect(c, 5, 5, 8, 19, true); }
            else if (n.equals("back")) { fill(c, 12, 6, 3, 12, 12, 18); fill(c, 21, 6, 12, 12, 21, 18); }
            else if (n.equals("fwd")) { fill(c, 3, 6, 12, 12, 3, 18); fill(c, 12, 6, 21, 12, 12, 18); }
            else if (n.equals("minus") || n.equals("plus")) {
                fill(c, 3, 9, 7, 9, 12, 4, 12, 20, 7, 15, 3, 15);
                line(c, 15, 12, 21, 12);
                if (n.equals("plus")) line(c, 18, 9, 18, 15);
            } else if (n.equals("video")) { rect(c, 3, 5, 21, 19, false); fill(c, 10, 9, 15, 12, 10, 15); }
            else if (n.equals("photo")) {
                rect(c, 3, 4, 21, 20, false);
                dot(c, 9, 9, 1.8f, true);
                line(c, 4, 18, 10, 13, 10, 13, 13, 16, 13, 16, 16, 12, 16, 12, 20, 17);
            } else if (n.equals("music")) {
                line(c, 9, 17, 9, 5, 9, 5, 19, 3, 19, 3, 19, 15);
                dot(c, 6.5f, 17, 2.5f, true);
                dot(c, 16.5f, 15, 2.5f, true);
            } else if (n.equals("subtitle")) { rect(c, 3, 5, 21, 19, false); line(c, 7, 15, 11, 15, 14, 15, 17, 15); }
            else if (n.equals("rotate")) {
                p.setStyle(Paint.Style.STROKE);
                c.drawArc(new RectF(5, 5, 19, 19), 0, 290, false, p);
                fill(c, 15, 3, 21, 7, 15, 10);
            } else if (n.equals("audio")) line(c, 4, 10, 4, 14, 8, 6, 8, 18, 12, 9, 12, 15, 16, 4, 16, 20, 20, 10, 20, 14);
            else if (n.equals("search")) { dot(c, 10, 10, 6, false); line(c, 15, 15, 20, 20); }
            else if (n.equals("trash")) {
                line(c, 4, 6, 20, 6, 9, 3, 15, 3);
                rect(c, 6, 9, 18, 21, false);
            } else if (n.equals("tune")) {
                line(c, 4, 6, 20, 6, 4, 12, 20, 12, 4, 18, 20, 18);
                dot(c, 9, 6, 2.5f, true);
                dot(c, 15, 12, 2.5f, true);
                dot(c, 8, 18, 2.5f, true);
            } else if (n.equals("home")) { line(c, 4, 11, 12, 4, 12, 4, 20, 11); rect(c, 6, 11, 18, 20, false); } else if (n.equals("chevron")) line(c, 9, 6, 15, 12, 15, 12, 9, 18); else if (n.equals("check")) line(c, 5, 13, 10, 18, 10, 18, 19, 7); else if (n.equals("tv")) { rect(c, 2, 4, 22, 17, false); line(c, 8, 21, 16, 21); }
            else if (n.equals("cast")) {
                fill(c, 4, 6, 13, 12, 4, 18);
                p.setStyle(Paint.Style.STROKE);
                c.drawArc(new RectF(9, 7, 18, 17), -55, 110, false, p);
                c.drawArc(new RectF(7, 3, 22, 21), -55, 110, false, p);
            }
            c.restore();
        }
    }
}
