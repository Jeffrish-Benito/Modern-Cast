package com.moderncast.tv;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.*;
import android.media.*;
import android.os.*;
import android.view.*;
import android.widget.*;
import com.moderncast.common.*;
import java.io.*;
import java.net.*;
import java.util.*;
import java.util.concurrent.*;

public class TvActivity extends Activity implements SurfaceHolder.Callback, Http.Handler {
    private final Handler ui = new Handler(Looper.getMainLooper());
    private FrameLayout root;
    private SurfaceView surface;
    private ImageView photo;
    private FrameLayout idle;
    private LinearLayout osd, music;
    private Ambient ambient;
    private ProgressBar bar;
    private FrameLayout splash;
    private ImageView splashLogo;
    private Scene scene;
    private TextView headline, how;
    private LinearLayout codeBox, steps;
    private long phoneSeen, endedAt, preparedAt;
    private boolean rendered;
    private String shownMode = "";
    private ImageView osdIcon;
    private TextView title, subView, info, clockView, statusView, osdTime, musicName;
    private final TextView[] digits = new TextView[6];
    private Mirror mirror;
    private long osdUntil, movedAt, exitAt;
    private boolean osdHidden, buffer;
    private Sound sound;
    private ReadAhead ahead;
    private int session, mirrorW, mirrorH;
    private final int[] tone = new int[5]; // voice, bass, treble, boost, tame
    private int lastPos, buffered, lastInfo;
    private boolean speedChanged;
    private MediaPlayer mp;
    private boolean surfaceReady, prepared, alive;
    private Http http;
    private DatagramSocket finder;
    private Subtitles subs;
    private String state = "idle", type = "", error = "", id = "", pin, name = "";
    private int generation, startAt, rotation, wrong;
    private long lockedUntil;
    // set from the phone
    private String scale = "fit", accent = "#8B7CFF";
    private float speed = 1f;
    private int skip = 10000;
    private String trans = "fade";
    private int subSize = 30, subDelay = 0;
    private boolean subYellow, showTitle = true;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        Crash.install(this);
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN
                | WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        SharedPreferences p = getPreferences(MODE_PRIVATE);
        pin = p.getString("pin6", null);
        if (pin == null) {
            pin = String.valueOf(100000 + new java.security.SecureRandom().nextInt(900000));
            p.edit().putString("pin6", pin).apply();
        }
        buildViews();
    }

    private int dp(float v) { return Ui.dp(this, v); }

    private void buildViews() {
        root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);
        surface = new SurfaceView(this);
        surface.getHolder().addCallback(this);
        root.addView(surface, new FrameLayout.LayoutParams(-1, -1, Gravity.CENTER));
        photo = new ImageView(this);
        photo.setBackgroundColor(Color.BLACK);
        photo.setVisibility(View.GONE);
        root.addView(photo, new FrameLayout.LayoutParams(-1, -1));

        buildHome();
        buildMusic();

        // our logo, gently breathing, until the first picture is ready
        splash = new FrameLayout(this);
        splash.setBackgroundColor(Color.BLACK);
        splashLogo = new ImageView(this);
        splashLogo.setImageResource(R.drawable.icon);
        splash.addView(splashLogo, new FrameLayout.LayoutParams(dp(96), dp(96), Gravity.CENTER));
        android.view.animation.Animation breathe = new android.view.animation.AlphaAnimation(.35f, 1f);
        breathe.setDuration(900);
        breathe.setRepeatCount(-1);
        breathe.setRepeatMode(android.view.animation.Animation.REVERSE);
        splashLogo.startAnimation(breathe);
        splash.setVisibility(View.GONE);
        root.addView(splash, new FrameLayout.LayoutParams(-1, -1));

        title = Ui.text(this, "", 22, Ui.TEXT, true);
        title.setPadding(dp(48), dp(30), dp(48), dp(30));
        title.setShadowLayer(8, 0, 2, Color.BLACK);
        title.setVisibility(View.GONE);
        root.addView(title, new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.LEFT));

        buildOsd();
        subView = Ui.text(this, "", subSize, Color.WHITE, false);
        subView.setGravity(Gravity.CENTER);
        subView.setShadowLayer(5, 2, 2, Color.BLACK);
        subView.setPadding(dp(48), 0, dp(48), dp(44));
        root.addView(subView, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));
        setContentView(root);
        applyAccent();
    }

    /** The TV is always laid out on the same 960 x 540 canvas, so nothing drifts apart on other screens. */
    @Override protected void attachBaseContext(Context c) {
        android.content.res.Configuration cfg =
                new android.content.res.Configuration(c.getResources().getConfiguration());
        android.util.DisplayMetrics m = c.getResources().getDisplayMetrics();
        int w = Math.max(m.widthPixels, m.heightPixels), h = Math.min(m.widthPixels, m.heightPixels);
        cfg.densityDpi = (int) (160 * Math.min(w / 960f, h / 540f));
        cfg.fontScale = 1f;
        super.attachBaseContext(c.createConfigurationContext(cfg));
    }

    private void buildHome() {
        idle = new FrameLayout(this);
        ambient = new Ambient(this);
        idle.addView(ambient, new FrameLayout.LayoutParams(-1, -1));

        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        ImageView logo = new ImageView(this);
        logo.setImageResource(R.drawable.icon);
        top.addView(logo, new LinearLayout.LayoutParams(dp(58), dp(58)));
        TextView brand = Ui.text(this, "Modern Cast", 28, Ui.TEXT, true);
        brand.setPadding(dp(16), 0, 0, 0);
        top.addView(brand, new LinearLayout.LayoutParams(0, -2, 1));
        clockView = Ui.text(this, "", 22, Ui.MUTED, false);
        top.addView(clockView);
        FrameLayout.LayoutParams tp = new FrameLayout.LayoutParams(-1, -2, Gravity.TOP);
        tp.setMargins(dp(56), dp(30), dp(56), 0);
        idle.addView(top, tp);

        // words and picture sit together in the middle: spare width goes to the two edges
        LinearLayout mid = new LinearLayout(this);
        mid.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout left = new LinearLayout(this);
        left.setOrientation(LinearLayout.VERTICAL);
        headline = Ui.text(this, "", 44, Ui.TEXT, true);
        headline.setLineSpacing(0, 1f);
        headline.setMaxLines(2);
        left.addView(headline);
        how = Ui.text(this, "", 18, Ui.MUTED, false);
        how.setPadding(0, dp(12), 0, dp(22));
        how.setMaxLines(2);
        left.addView(how);
        codeBox = new LinearLayout(this);
        codeBox.setPadding(dp(28), dp(8), dp(28), dp(8));
        for (int i = 0; i < 6; i++) {
            digits[i] = Ui.text(this, "", 58, Ui.TEXT, true);
            digits[i].setGravity(Gravity.CENTER);
            digits[i].setIncludeFontPadding(false);
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(dp(46), dp(84));
            p.setMargins(0, 0, dp(i == 2 ? 24 : 0), 0);
            codeBox.addView(digits[i], p);
        }
        left.addView(codeBox, new LinearLayout.LayoutParams(-2, -2));
        mid.addView(left, new LinearLayout.LayoutParams(dp(384), -2));
        scene = new Scene(this);
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(dp(440), dp(350));
        sp.setMargins(dp(20), 0, 0, 0);
        mid.addView(scene, sp);
        FrameLayout.LayoutParams mp2 = new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER);
        mp2.setMargins(0, 0, 0, dp(8));
        idle.addView(mid, mp2);

        LinearLayout bottom = new LinearLayout(this);
        bottom.setOrientation(LinearLayout.VERTICAL);
        steps = new LinearLayout(this);
        steps.setGravity(Gravity.CENTER);
        for (String step : new String[] { "1  Join the same Wi-Fi or hotspot", "2  Open Modern Cast on your phone",
                "3  Enter the code" }) {
            TextView t = Ui.text(this, step, 14, Ui.TEXT, false);
            t.setPadding(dp(16), dp(8), dp(16), dp(8));
            t.setBackground(Ui.box(this, 0x14FFFFFF, 20));
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-2, -2);
            p.setMargins(dp(6), 0, dp(6), 0);
            steps.addView(t, p);
        }
        bottom.addView(steps);
        LinearLayout line = new LinearLayout(this);
        line.setPadding(0, dp(12), 0, 0);
        statusView = Ui.text(this, "", 14, Ui.BAD, false);
        statusView.setSingleLine();
        line.addView(statusView, new LinearLayout.LayoutParams(0, -2, 1));
        info = Ui.text(this, "", 14, 0xB3FFFFFF, false);
        line.addView(info);
        bottom.addView(line);
        FrameLayout.LayoutParams bp = new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM);
        bp.setMargins(dp(56), 0, dp(56), dp(22));
        idle.addView(bottom, bp);
        root.addView(idle, new FrameLayout.LayoutParams(-1, -1));
    }

    private void buildMusic() {
        music = new LinearLayout(this);
        music.setOrientation(LinearLayout.VERTICAL);
        music.setGravity(Gravity.CENTER);
        ImageView art = new ImageView(this);
        art.setImageDrawable(new Ui.Icon(this, "music", Color.WHITE, 90));
        art.setScaleType(ImageView.ScaleType.CENTER);
        art.setTag("art");
        music.addView(art, new LinearLayout.LayoutParams(dp(210), dp(210)));
        musicName = Ui.text(this, "", 28, Ui.TEXT, true);
        musicName.setGravity(Gravity.CENTER);
        musicName.setPadding(dp(60), dp(28), dp(60), dp(40));
        musicName.setMaxLines(2);
        music.addView(musicName);
        music.setVisibility(View.GONE);
        root.addView(music, new FrameLayout.LayoutParams(-1, -1));
    }

    private void buildOsd() {
        osd = new LinearLayout(this);
        osd.setGravity(Gravity.CENTER_VERTICAL);
        osd.setPadding(dp(24), dp(16), dp(24), dp(16));
        osd.setBackground(Ui.box(this, 0xD9121725, 22));
        osdIcon = new ImageView(this);
        osd.addView(osdIcon);
        bar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        bar.setMax(1000);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, dp(10), 1);
        p.setMargins(dp(20), 0, dp(20), 0);
        osd.addView(bar, p);
        osdTime = Ui.text(this, "", 18, Ui.TEXT, false);
        osd.addView(osdTime);
        osd.setVisibility(View.GONE);
        FrameLayout.LayoutParams op = new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM);
        op.setMargins(dp(48), 0, dp(48), dp(34));
        root.addView(osd, op);
    }

    private void applyAccent() {
        int c;
        try { c = Color.parseColor(accent); } catch (IllegalArgumentException e) { return; }
        ambient.setAccent(c);
        scene.setAccent(c);
        android.graphics.drawable.GradientDrawable ring = Ui.box(this, 0xFF1C1C2C, 52);
        ring.setStroke(dp(2), c);
        codeBox.setBackground(ring);
        Ui.lift(codeBox, 10);
        music.setBackground(new Ui.Backdrop(c));
        bar.setProgressTintList(android.content.res.ColorStateList.valueOf(c));
        for (TextView d : digits) d.setTextColor(Ui.TEXT);
        music.findViewWithTag("art").setBackground(Ui.glow(this, c, 44));
    }

    private void showOsd() { osdHidden = false; osdUntil = System.currentTimeMillis() + 3500; }

    private static String time(int ms) {
        int s = ms / 1000;
        return s >= 3600 ? String.format("%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60)
                : String.format("%d:%02d", s / 60, s % 60);
    }

    private void updateOsd() {
        boolean show = prepared && !osdHidden && (state.equals("paused") || type.equals("audio")
                || System.currentTimeMillis() < osdUntil);
        osd.setVisibility(show ? View.VISIBLE : View.GONE);
        subView.setTranslationY(show ? -dp(84) : 0);
        if (!show) return;
        int pos = mp.getCurrentPosition(), dur = Math.max(1, mp.getDuration());
        bar.setProgress((int) (pos * 1000L / dur));
        osdTime.setText(time(pos) + " / " + time(dur));
        String icon = state.equals("paused") ? "play" : "pause";
        if (!icon.equals(osdIcon.getTag())) {
            osdIcon.setTag(icon);
            osdIcon.setImageDrawable(new Ui.Icon(this, icon, Ui.TEXT, 28));
        }
    }

    @Override protected void onStart() {
        super.onStart();
        alive = true;
        session = ((AudioManager) getSystemService(Context.AUDIO_SERVICE)).generateAudioSessionId();
        sound = new Sound(session);
        applySound();
        try { ahead = new ReadAhead(); }
        catch (IOException e) { error = "Buffering is not available: " + e.getMessage(); }
        try {
            http = new Http(Http.TV_PORT, this);
            startFinder();
            mirror = new Mirror(screen);
        } catch (IOException e) {
            error = "Could not start: " + e.getMessage();
        }
        for (int i = 0; i < 6; i++) digits[i].setText(pin.substring(i, i + 1));
        ui.post(tick);
    }

    /** Leaving the app frees everything: important on a 1 GB TV. */
    @Override protected void onStop() {
        super.onStop();
        alive = false;
        ui.removeCallbacksAndMessages(null);
        release();
        if (http != null) http.close();
        if (finder != null) finder.close();
        if (mirror != null) mirror.close();
        if (sound != null) sound.release();
        if (ahead != null) ahead.close();
        finish();
    }

    @Override protected void onDestroy() {
        super.onDestroy();
        if (isFinishing()) android.os.Process.killProcess(android.os.Process.myPid());
    }

    private void startFinder() throws IOException {
        finder = new DatagramSocket(null);
        finder.setReuseAddress(true);
        finder.bind(new InetSocketAddress(Http.FIND_PORT));
        final DatagramSocket s = finder;
        new Thread() {
            public void run() {
                byte[] buf = new byte[64];
                while (!s.isClosed()) {
                    try {
                        DatagramPacket in = new DatagramPacket(buf, buf.length);
                        s.receive(in);
                        if (!new String(buf, 0, in.getLength(), "UTF-8").equals("TVCAST?")) continue;
                        byte[] out = ("TVCAST " + Build.MODEL).getBytes("UTF-8");
                        s.send(new DatagramPacket(out, out.length, in.getSocketAddress()));
                    } catch (IOException e) {
                        if (s.isClosed()) return;
                    }
                }
            }
        }.start();
    }

    private static String addresses() {
        StringBuilder b = new StringBuilder();
        try {
            for (NetworkInterface n : Collections.list(NetworkInterface.getNetworkInterfaces()))
                for (InetAddress a : Collections.list(n.getInetAddresses()))
                    if (a instanceof Inet4Address && !a.isLoopbackAddress()) b.append(a.getHostAddress()).append("  ");
        } catch (SocketException ignored) { }
        return b.length() == 0 ? "Not connected to a network" : "IP " + b.toString().trim();
    }

    private final Runnable tick = new Runnable() {
        int n;
        public void run() {
            if (!alive) return;
            if (n++ % 15 == 0 && idle.getVisibility() == View.VISIBLE) {
                info.setText(Build.MODEL + "  " + addresses().replace("IP ", ""));
                clockView.setText(android.text.format.DateFormat.getTimeFormat(TvActivity.this)
                        .format(new java.util.Date()));
            }
            statusView.setText(error);
            boolean waiting = state.equals("loading") || (state.equals("playing") && type.equals("video")
                    && !rendered && System.currentTimeMillis() - preparedAt < 4000);
            if (photo.getVisibility() == View.VISIBLE) waiting = false; // keep the last slide up
            splash.setVisibility(waiting ? View.VISIBLE : View.GONE);
            updateHome();
            updateOsd();
            watchForStall();
            String s = subs != null && prepared ? subs.at(mp.getCurrentPosition() - subDelay) : "";
            if (!s.contentEquals(subView.getText())) subView.setText(s);
            ui.postDelayed(this, 200);
        }
    };

    // ---- remote control of the TV itself ----
    @Override public boolean onKeyDown(int key, KeyEvent e) {
        if (key == KeyEvent.KEYCODE_ESCAPE) { onBackPressed(); return true; }
        if (key == KeyEvent.KEYCODE_DPAD_CENTER || key == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE) {
            pause(state.equals("playing"));
            return true;
        }
        if (key == KeyEvent.KEYCODE_DPAD_LEFT) { seekBy(-skip); return true; }
        if (key == KeyEvent.KEYCODE_DPAD_RIGHT) { seekBy(skip); return true; }
        return super.onKeyDown(key, e);
    }

    /** Exit closes the player bar first; two quick presses stop playback, or leave the app from home. */
    @Override public void onBackPressed() {
        boolean busy = idle.getVisibility() != View.VISIBLE || state.equals("loading");
        if (busy && (osd.getVisibility() == View.VISIBLE || title.getVisibility() == View.VISIBLE)) {
            osdHidden = true;
            osdUntil = 0;
            osd.setVisibility(View.GONE);
            title.setVisibility(View.GONE);
            exitAt = 0;
            return;
        }
        long now = System.currentTimeMillis();
        if (now - exitAt > 2500) {
            exitAt = now;
            Toast.makeText(this, busy ? "Press Exit again to stop" : "Press Exit again to close",
                    Toast.LENGTH_SHORT).show();
            return;
        }
        exitAt = 0;
        if (busy) stopMedia("idle");
        else super.onBackPressed();
    }

    // ---- screen mirroring ----
    private boolean allowed(String given) {
        long now = System.currentTimeMillis();
        if (now < lockedUntil) return false;
        if (pin.equals(given)) return true;
        if (++wrong >= 5) { wrong = 0; lockedUntil = now + 60000; }
        return false;
    }

    private <T> T onScreen(Callable<T> c) {
        FutureTask<T> task = new FutureTask<T>(c);
        ui.post(task);
        try { return task.get(5, TimeUnit.SECONDS); }
        catch (Exception e) { return null; }
    }

    private final Mirror.Screen screen = new Mirror.Screen() {
        public boolean allow(final String given) {
            Boolean ok = onScreen(new Callable<Boolean>() { public Boolean call() { return allowed(given); } });
            return ok != null && ok;
        }

        public Surface open() {
            return onScreen(new Callable<Surface>() {
                public Surface call() {
                    if (!surfaceReady || !alive) return null;
                    stopMedia("loading");
                    state = "mirror";
                    type = "mirror";
                    photo.setVisibility(View.GONE);
                    music.setVisibility(View.GONE);
                    osd.setVisibility(View.GONE);
                    idle.setVisibility(View.GONE);
                    return surface.getHolder().getSurface();
                }
            });
        }

        public void size(final int w, final int h) {
            ui.post(new Runnable() { public void run() {
                if (!state.equals("mirror")) return;
                mirrorW = w;
                mirrorH = h;
                layoutSurface(w, h);
            } });
        }

        public int session() { return session; }

        public void closed(final String why) {
            ui.post(new Runnable() { public void run() {
                if (!alive || !state.equals("mirror")) return;
                state = "idle";
                stopMedia("idle");
                error = why;
            } });
        }
    };

    // ---- commands from the phone ----
    public void handle(final Http.Request r, OutputStream out) throws IOException {
        FutureTask<String[]> task = new FutureTask<String[]>(new Callable<String[]>() {
            public String[] call() { return command(r); }
        });
        ui.post(task);
        try {
            String[] res = task.get(5, TimeUnit.SECONDS);
            Http.text(out, res[0], res[1]);
        } catch (Exception e) {
            Http.text(out, "503 Busy", "");
        }
    }

    private String[] command(Http.Request r) {
        long now = System.currentTimeMillis();
        if (now < lockedUntil) return new String[] { "429 Too Many Requests", "" };
        if (!pin.equals(r.q.get("pin"))) {
            if (++wrong >= 5) { wrong = 0; lockedUntil = now + 60000; }
            return new String[] { "403 Forbidden", "" };
        }
        wrong = 0;
        phoneSeen = now;
        if (r.path.equals("/set")) apply(r);
        else if (r.path.equals("/play")) play(r);
        else if (r.path.equals("/pause")) pause(true);
        else if (r.path.equals("/resume")) pause(false);
        else if (r.path.equals("/seek")) seek(r.num("ms", 0));
        else if (r.path.equals("/skip")) seekBy(r.num("ms", 0));
        else if (r.path.equals("/stop")) stopMedia("idle");
        else if (r.path.equals("/rotate")) { rotation = (rotation + 90) % 360; layoutPhoto(); }
        else if (r.path.equals("/track")) {
            if (prepared) try { mp.selectTrack(r.num("i", 0)); }
            catch (RuntimeException e) { error = "This audio track can't be selected"; }
        } else if (r.path.equals("/sub")) {
            if (source(r, "sub") == null) { subs = null; subView.setText(""); }
            else loadSubtitles(source(r, "sub"), generation);
        }
        else if (r.path.equals("/volume")) {
            int d = r.num("d", 1);
            ((AudioManager) getSystemService(Context.AUDIO_SERVICE)).adjustStreamVolume(AudioManager.STREAM_MUSIC,
                    d > 0 ? AudioManager.ADJUST_RAISE : d < 0 ? AudioManager.ADJUST_LOWER
                            : AudioManager.ADJUST_TOGGLE_MUTE, AudioManager.FLAG_SHOW_UI);
        } else if (r.path.equals("/clearcrash")) Crash.clear(this);
        else if (r.path.equals("/quit")) ui.postDelayed(new Runnable() { public void run() { finish(); } }, 300);
        return new String[] { "200 OK", status() };
    }

    private String status() {
        StringBuilder tracks = new StringBuilder();
        int pos = 0, dur = 0;
        if (prepared) {
            pos = mp.getCurrentPosition();
            dur = mp.getDuration();
            try {
                MediaPlayer.TrackInfo[] t = mp.getTrackInfo();
                for (int i = 0; i < t.length; i++)
                    if (t[i].getTrackType() == MediaPlayer.TrackInfo.MEDIA_TRACK_TYPE_AUDIO)
                        tracks.append(i).append(':').append(t[i].getLanguage()).append(',');
            } catch (RuntimeException ignored) { }
        }
        return "state=" + state + "\nid=" + id + "\npos=" + pos + "\ndur=" + dur + "\ntracks=" + tracks
                + "\nnote=" + enc(sound == null ? "" : sound.problem) + "\nerror=" + enc(error) + "\ncrash=" + enc(Crash.read(this)) + "\n";
    }

    private static String enc(String s) {
        try { return URLEncoder.encode(s, "UTF-8"); } catch (UnsupportedEncodingException e) { return ""; }
    }

    private void applySound() {
        if (sound != null) sound.set(tone[0], tone[1], tone[2], tone[3], tone[4]);
    }

    private void apply(Http.Request r) {
        scale = r.get("scale", scale);
        speed = r.num("speed", Math.round(speed * 100)) / 100f;
        subSize = r.num("subsize", subSize);
        subDelay = r.num("subdelay", subDelay);
        subYellow = r.num("subyellow", subYellow ? 1 : 0) == 1;
        showTitle = r.num("title", showTitle ? 1 : 0) == 1;
        accent = r.get("accent", accent);
        skip = r.num("skip", skip);
        trans = r.get("trans", trans);
        applyAccent();
        subView.setTextSize(subSize);
        subView.setTextColor(subYellow ? Color.YELLOW : Color.WHITE);
        buffer = r.num("buffer", buffer ? 1 : 0) == 1;
        String[] names = { "voice", "bass", "treble", "boost", "tame" };
        for (int i = 0; i < names.length; i++) tone[i] = r.num(names[i], tone[i]);
        applySound();
        if (state.equals("mirror")) layoutSurface(mirrorW, mirrorH);
        else { layoutVideo(); layoutPhoto(); }
        if (state.equals("playing")) applySpeed();
    }

    /** Media URLs always point back at the phone that sent the command. */
    private String source(Http.Request r, String key) {
        String path = r.get(key, "");
        return path.startsWith("/m/") ? "http://" + r.ip + ":" + r.num("port", 0) + path : null;
    }

    private void play(Http.Request r) {
        String url = source(r, "path");
        if (url == null) return;
        endedAt = 0;
        stopMedia("loading");
        final int gen = generation;
        type = r.get("type", "video");
        id = r.get("id", "");
        startAt = r.num("at", 0);
        rotation = r.num("rot", 0);
        String name = r.get("name", "");
        title.setText(name);
        if (type.equals("photo")) { loadPhoto(url, gen); return; }
        photo.setImageDrawable(null);
        photo.setVisibility(View.GONE);
        idle.setVisibility(View.GONE);
        music.setVisibility(type.equals("audio") ? View.VISIBLE : View.GONE);
        musicName.setText(name);
        showOsd();
        title.setVisibility(type.equals("video") && showTitle ? View.VISIBLE : View.GONE);
        ui.postDelayed(new Runnable() {
            public void run() { if (gen == generation) title.setVisibility(View.GONE); }
        }, 4000);
        loadSubtitles(source(r, "sub"), gen);
        try {
            mp = new MediaPlayer();
            mp.setAudioStreamType(AudioManager.STREAM_MUSIC);
            mp.setAudioSessionId(session);
            if (surfaceReady) mp.setDisplay(surface.getHolder());
            mp.setOnPreparedListener(new MediaPlayer.OnPreparedListener() {
                public void onPrepared(MediaPlayer m) {
                    if (gen != generation) return;
                    prepared = true;
                    preparedAt = System.currentTimeMillis();
                    if (startAt > 0) m.seekTo(startAt);
                    layoutVideo();
                    m.start();
                    state = "playing";
                    lastPos = -1;
                    movedAt = System.currentTimeMillis();
                    applySpeed();
                }
            });
            mp.setOnVideoSizeChangedListener(new MediaPlayer.OnVideoSizeChangedListener() {
                public void onVideoSizeChanged(MediaPlayer m, int w, int h) { if (gen == generation) layoutVideo(); }
            });
            mp.setOnCompletionListener(new MediaPlayer.OnCompletionListener() {
                public void onCompletion(MediaPlayer m) { if (gen == generation) {
                    endedAt = System.currentTimeMillis();
                    stopMedia("ended");
                } }
            });
            mp.setOnErrorListener(new MediaPlayer.OnErrorListener() {
                public boolean onError(MediaPlayer m, int what, int extra) {
                    if (gen != generation) return true;
                    stopMedia("error");
                    error = "This TV could not play the file (" + what + "/" + extra + ")";
                    return true;
                }
            });
            mp.setOnBufferingUpdateListener(new MediaPlayer.OnBufferingUpdateListener() {
                public void onBufferingUpdate(MediaPlayer m, int percent) { if (gen == generation) buffered = percent; }
            });
            mp.setOnInfoListener(new MediaPlayer.OnInfoListener() {
                public boolean onInfo(MediaPlayer m, int what, int extra) {
                    if (gen == generation) {
                        lastInfo = what;
                        if (what == MediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START) rendered = true;
                    }
                    return false;
                }
            });
            mp.setDataSource(buffer && ahead != null ? ahead.wrap(url) : url);
            mp.prepareAsync();
        } catch (Exception e) {
            stopMedia("error");
            error = "Could not open the file: " + e.getMessage();
        }
    }

    /** The waiting screen says what is going on: ready, phone connected, or just finished. */
    private void updateHome() {
        long now = System.currentTimeMillis();
        String mode = now - endedAt < 20000 ? "ended" : now - phoneSeen < 4000 ? "linked" : "ready";
        if (mode.equals(shownMode) || idle.getVisibility() != View.VISIBLE) return;
        shownMode = mode;
        headline.setText(mode.equals("ended") ? "That's a wrap" : mode.equals("linked")
                ? "You're connected" : "Movie night\nstarts here");
        how.setText(mode.equals("ended") ? "Pick what's next on your phone" : mode.equals("linked")
                ? "Choose a movie, photo or song on your phone" : "Open Modern Cast on your phone and type");
        steps.setVisibility(mode.equals("ready") ? View.VISIBLE : View.INVISIBLE);
        codeBox.setVisibility(mode.equals("ready") ? View.VISIBLE : View.GONE);
        for (View v : new View[] { headline, how, codeBox }) {
            v.setAlpha(0);
            v.animate().alpha(1).setDuration(450);
        }
    }

    /** Tells the phone, in plain words, when a video is not moving. */
    private void watchForStall() {
        if (!prepared || !state.equals("playing")) {
            movedAt = System.currentTimeMillis();
            return;
        }
        int pos = mp.getCurrentPosition();
        if (pos != lastPos) {
            lastPos = pos;
            movedAt = System.currentTimeMillis();
            if (error.startsWith("This video")) error = "";
        } else if (System.currentTimeMillis() - movedAt > 6000) {
            error = "This video is not playing. Try stopping and starting it again.";
        }
    }

    private void applySpeed() {
        if (!prepared || (speed == 1f && !speedChanged)) return;
        speedChanged = true;
        try { mp.setPlaybackParams(mp.getPlaybackParams().setSpeed(speed)); }
        catch (RuntimeException e) { error = "Speed change is not supported for this file"; }
    }

    private void pause(boolean p) {
        if (!prepared) return;
        showOsd();
        if (p) { mp.pause(); state = "paused"; }
        else { mp.start(); state = "playing"; applySpeed(); }
    }

    private void seek(int ms) {
        if (!prepared) return;
        showOsd();
        mp.seekTo(Math.max(0, Math.min(ms, mp.getDuration())));
    }

    private void seekBy(int d) { if (prepared) seek(mp.getCurrentPosition() + d); }

    private void release() {
        generation++;
        prepared = false;
        speedChanged = false;
        buffered = 0;
        rendered = false;
        lastInfo = 0;
        subs = null;
        if (mp != null) { mp.release(); mp = null; }
    }

    private void stopMedia(String next) {
        release();
        if (state.equals("mirror") && mirror != null) mirror.stop();
        state = next;
        error = "";
        subView.setText("");
        title.setVisibility(View.GONE);
        if (!next.equals("loading")) {
            photo.setImageDrawable(null);
            photo.setVisibility(View.GONE);
            music.setVisibility(View.GONE);
            osd.setVisibility(View.GONE);
            splash.setVisibility(View.GONE);
            idle.setVisibility(View.VISIBLE);
            ambient.invalidate();
        }
    }

    private static byte[] download(String url, int max) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(5000);
        c.setReadTimeout(15000);
        InputStream in = c.getInputStream();
        try {
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            byte[] b = new byte[32768];
            for (int n; (n = in.read(b)) > 0; ) {
                o.write(b, 0, n);
                if (o.size() > max) throw new IOException("file too large");
            }
            return o.toByteArray();
        } finally {
            in.close();
        }
    }

    /** Many subtitle files are not UTF-8. */
    private static String decode(byte[] d) throws IOException {
        if (d.length > 1 && d[0] == (byte) 0xFF && d[1] == (byte) 0xFE) return new String(d, "UTF-16");
        if (d.length > 1 && d[0] == (byte) 0xFE && d[1] == (byte) 0xFF) return new String(d, "UTF-16");
        try {
            return java.nio.charset.Charset.forName("UTF-8").newDecoder().decode(java.nio.ByteBuffer.wrap(d)).toString();
        } catch (java.nio.charset.CharacterCodingException e) {
            return new String(d, "windows-1252");
        }
    }

    private void loadSubtitles(final String url, final int gen) {
        if (url == null) return;
        new Thread() {
            public void run() {
                try {
                    final Subtitles s = new Subtitles(decode(download(url, 2 * 1024 * 1024)));
                    ui.post(new Runnable() { public void run() { if (gen == generation) subs = s; } });
                } catch (IOException ignored) { }
            }
        }.start();
    }

    private void loadPhoto(final String url, final int gen) {
        new Thread() {
            public void run() {
                Bitmap bmp = null;
                try {
                    byte[] d = download(url, 30 * 1024 * 1024);
                    BitmapFactory.Options o = new BitmapFactory.Options();
                    o.inJustDecodeBounds = true;
                    BitmapFactory.decodeByteArray(d, 0, d.length, o);
                    o.inSampleSize = 1;
                    while (o.outWidth / o.inSampleSize > 1920 || o.outHeight / o.inSampleSize > 1920) o.inSampleSize *= 2;
                    o.inJustDecodeBounds = false;
                    bmp = BitmapFactory.decodeByteArray(d, 0, d.length, o);
                } catch (IOException ignored) {
                } catch (OutOfMemoryError ignored) { }
                final Bitmap result = bmp;
                ui.post(new Runnable() {
                    public void run() {
                        if (gen != generation) return;
                        if (result == null) {
                            stopMedia("error");
                            error = "Could not show this photo";
                            return;
                        }
                        photo.setImageBitmap(result);
                        photo.setVisibility(View.VISIBLE);
                        idle.setVisibility(View.GONE);
                        music.setVisibility(View.GONE);
                        state = "photo";
                        layoutPhoto();
                        enterPhoto();
                    }
                });
            }
        }.start();
    }

    private void enterPhoto() {
        photo.animate().cancel();
        photo.setAlpha(1f);
        photo.setTranslationX(0);
        photo.setScaleX(1);
        photo.setScaleY(1);
        if (trans.equals("none")) return;
        photo.setAlpha(0f);
        if (trans.equals("slide")) photo.setTranslationX(root.getWidth() / 3f);
        if (trans.equals("zoom")) { photo.setScaleX(1.12f); photo.setScaleY(1.12f); }
        photo.animate().alpha(1).translationX(0).scaleX(1).scaleY(1).setDuration(trans.equals("fade") ? 600 : 500);
    }

    private void layoutPhoto() {
        int w = root.getWidth(), h = root.getHeight();
        boolean side = rotation % 180 != 0;
        FrameLayout.LayoutParams p = new FrameLayout.LayoutParams(side ? h : -1, side ? w : -1, Gravity.CENTER);
        photo.setLayoutParams(p);
        boolean shrink = scale.equals("shrink");
        photo.setPadding(shrink ? (side ? h : w) / 20 : 0, shrink ? (side ? w : h) / 20 : 0,
                shrink ? (side ? h : w) / 20 : 0, shrink ? (side ? w : h) / 20 : 0);
        photo.setRotation(rotation);
        photo.setScaleType(scale.equals("fill") ? ImageView.ScaleType.CENTER_CROP
                : scale.equals("stretch") ? ImageView.ScaleType.FIT_XY : ImageView.ScaleType.FIT_CENTER);
    }

    private void layoutVideo() {
        layoutSurface(prepared ? mp.getVideoWidth() : 0, prepared ? mp.getVideoHeight() : 0);
    }

    /** Fit, fill, stretch, or shrink (a margin for TVs that cut off the edges). */
    private void layoutSurface(int vw, int vh) {
        int w = root.getWidth(), h = root.getHeight();
        int lw = -1, lh = -1;
        if (scale.equals("shrink")) { lw = w * 9 / 10; lh = h * 9 / 10; }
        if (vw > 0 && vh > 0 && !scale.equals("stretch")) {
            float fx = w / (float) vw, fy = h / (float) vh;
            float f = scale.equals("fill") ? Math.max(fx, fy)
                    : Math.min(fx, fy) * (scale.equals("shrink") ? .9f : 1f);
            lw = Math.round(vw * f);
            lh = Math.round(vh * f);
        }
        surface.setLayoutParams(new FrameLayout.LayoutParams(lw, lh, Gravity.CENTER));
    }

    public void surfaceCreated(SurfaceHolder h) {
        surfaceReady = true;
        if (mp != null) mp.setDisplay(h);
    }

    public void surfaceChanged(SurfaceHolder h, int f, int w, int ht) { }

    public void surfaceDestroyed(SurfaceHolder h) {
        surfaceReady = false;
        if (mp != null) mp.setDisplay(null);
    }
}
