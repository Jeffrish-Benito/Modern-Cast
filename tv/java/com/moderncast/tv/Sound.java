package com.moderncast.tv;

import android.media.audiofx.Equalizer;
import android.media.audiofx.LoudnessEnhancer;

/** Voice clarity, tone, extra volume and a guard against sudden loud moments. */
class Sound {
    private final int session;
    private Equalizer eq;
    private LoudnessEnhancer louder;
    private Object guard; // DynamicsProcessing, Android 9+, reached by reflection
    private String applied = "";
    /** What this TV could not do, in plain words. */
    String problem = "";

    Sound(int session) { this.session = session; }

    /** voice 0..3, bass and treble -2..2, boost 0..3, tame 0 or 1. */
    void set(int voice, int bass, int treble, int boost, int tame) {
        String key = voice + " " + bass + " " + treble + " " + boost + " " + tame;
        if (key.equals(applied)) return;
        applied = key;
        problem = "";
        try {
            boolean wanted = voice != 0 || bass != 0 || treble != 0;
            if (wanted && eq == null) eq = new Equalizer(0, session);
            if (eq != null) {
                short[] range = eq.getBandLevelRange();
                for (short b = 0; b < eq.getNumberOfBands(); b++) {
                    int hz = eq.getCenterFreq(b) / 1000, level = 0;
                    if (hz >= 500 && hz <= 5000) level += voice * 250;
                    if (hz < 300) level += bass * 300 - voice * 150;
                    if (hz > 3500) level += treble * 300;
                    eq.setBandLevel(b, (short) Math.max(range[0], Math.min(range[1], level)));
                }
                eq.setEnabled(wanted);
            }
        } catch (RuntimeException e) {
            problem = "This TV does not support voice and tone controls";
        }
        try {
            if (boost > 0 && louder == null) louder = new LoudnessEnhancer(session);
            if (louder != null) {
                louder.setTargetGain(boost * 400);
                louder.setEnabled(boost > 0);
            }
        } catch (RuntimeException e) {
            problem = "This TV does not support volume boost";
        }
        try {
            if (tame == 1 && guard == null) guard = guard();
            if (guard != null) guard.getClass().getMethod("setEnabled", boolean.class).invoke(guard, tame == 1);
        } catch (Exception e) {
            problem = "This TV can't soften loud moments";
        }
    }

    /** A gentle compressor plus a hard ceiling. */
    private Object guard() throws Exception {
        String root = "android.media.audiofx.DynamicsProcessing";
        Class<?> builder = Class.forName(root + "$Config$Builder"), config = Class.forName(root + "$Config"),
                band = Class.forName(root + "$MbcBand"), limiter = Class.forName(root + "$Limiter");
        Class<?> i = int.class, z = boolean.class, f = float.class;
        Object b = builder.getConstructor(i, i, z, i, z, i, z, i, z)
                .newInstance(0, 2, false, 0, true, 1, false, 0, true);
        Object c = builder.getMethod("build").invoke(b);
        Object squeeze = band.getConstructor(z, f, f, f, f, f, f, f, f, f, f)
                .newInstance(true, 20000f, 5f, 200f, 3f, -26f, 6f, -90f, 1f, 0f, 5f);
        config.getMethod("setMbcBandAllChannelsTo", i, band).invoke(c, 0, squeeze);
        Object ceiling = limiter.getConstructor(z, z, i, f, f, f, f, f)
                .newInstance(true, true, 0, 1f, 80f, 10f, -8f, 0f);
        config.getMethod("setLimiterAllChannelsTo", limiter).invoke(c, ceiling);
        return Class.forName(root).getConstructor(i, i, config).newInstance(0, session, c);
    }

    void release() {
        if (eq != null) eq.release();
        if (louder != null) louder.release();
        if (guard != null) try { guard.getClass().getMethod("release").invoke(guard); } catch (Exception ignored) { }
        eq = null;
        louder = null;
        guard = null;
        applied = "";
    }
}
