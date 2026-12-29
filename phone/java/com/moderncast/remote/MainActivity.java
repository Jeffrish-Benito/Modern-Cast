package com.moderncast.remote;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.content.*;
import android.content.res.ColorStateList;
import android.graphics.*;
import android.net.Uri;
import android.os.*;
import android.provider.DocumentsContract;
import android.text.InputType;
import android.text.TextUtils;
import android.view.*;
import android.widget.*;
import com.moderncast.common.Crash;
import com.moderncast.common.Ui;
import java.util.*;
import java.util.concurrent.*;

public class MainActivity extends Activity {
    static MainActivity current;
    private static final String[] ACCENTS = { "#8B7CFF", "#4F8CFF", "#10B981", "#F59E0B", "#F43F5E" };

    private final Handler ui = new Handler();
    private final ExecutorService thumbs = Executors.newSingleThreadExecutor();
    private final Map<Uri, Bitmap> cache = new HashMap<Uri, Bitmap>();
    private SharedPreferences prefs;
    private final ScrollView[] pages = new ScrollView[2];
    private static final String[] REPEAT = { "Play next", "Repeat one", "Repeat all", "Stop after" };
    private final List<TextView> chipLabels = new ArrayList<TextView>();
    private TextView where;
    private FrameLayout artHolder;
    private LinearLayout empty, controls, timeline, chips;
    private ImageButton skipBack, skipForward;
    private android.animation.ObjectAnimator spin;
    private String kind = "";
    private final TextView[] tabs = new TextView[3];
    private LinearLayout page, queueBox;
    private FrameLayout body;
    private TextView chip, now, elapsed, total, miniName, miniState;
    private LinearLayout mini, setup, setupBody;
    private ImageView miniArt;
    private ImageButton miniPlay;
    private int step;
    private Radar radar;
    private TextView mirrorText, stopLive;
    private LinearLayout livePanel;
    private String shownNote = "";
    private static final String[] FITS = { "fit", "fill", "stretch", "shrink" },
            FIT_NAMES = { "Fit", "Fill", "Stretch", "Shrink" };
    private int playAfterConnect = -1;
    private Uri followAfterPermission;
    private String typed = "";
    private boolean changingTv, autoTried;
    private LinearLayout dashboard;
    private long waitingSince;
    private long searchedAt;
    private String setupMessage = "", pinText = "";
    private TextView setupNote;
    private Button setupButton;
    private ImageView art;
    private SeekBar seek;
    private ImageButton playPause;
    private boolean dragging, tvCrashShown;
    private int accent, tab;
    private String shownIcon = "", shownArt = "";

    @Override protected void attachBaseContext(Context base) { super.attachBaseContext(Ui.comfortable(base)); }

    private FrameLayout frameRoot;
    private View settingsPage;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        Crash.install(this);
        current = this;
        prefs = getSharedPreferences("s", MODE_PRIVATE);
        startService(new Intent(this, CastService.class));
        build();
        if (prefs.getString("pin", "").length() == 6) ui.postDelayed(new Runnable() { public void run() { if (svc() != null) svc().connect(); } }, 600);
        if (Build.VERSION.SDK_INT >= 33)
            requestPermissions(new String[] { "android.permission.POST_NOTIFICATIONS" }, 1);
        if (b == null) shared(getIntent());
        String c = Crash.read(this);
        if (c.length() > 0) { dialog("Sorry about that", "Modern Cast closed unexpectedly last time. It's ready again."); Crash.clear(this); }
    }

    @Override protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        setIntent(i);
        shared(i);
    }

    /** Files sent here with another app's Share button. */
    private void shared(Intent i) {
        String a = i.getAction();
        final List<Uri> list = new ArrayList<Uri>();
        if (Intent.ACTION_SEND.equals(a)) {
            Uri u = i.getParcelableExtra(Intent.EXTRA_STREAM);
            if (u != null) list.add(u);
        } else if (Intent.ACTION_SEND_MULTIPLE.equals(a)) {
            ArrayList<Uri> all = i.getParcelableArrayListExtra(Intent.EXTRA_STREAM);
            if (all != null) list.addAll(all);
        }
        final String mime = i.getType();
        if (list.isEmpty() || mime == null) return;
        ui.postDelayed(new Runnable() { public void run() {
            if (svc() == null) return;
            take(list, mime.startsWith("video") ? "video" : mime.startsWith("audio") ? "audio" : "photo");
        } }, 700);
    }

    /** The phone's volume keys work the TV while something is on it. */
    @Override public boolean dispatchKeyEvent(KeyEvent e) {
        int k = e.getKeyCode();
        CastService s = svc();
        if ((k == KeyEvent.KEYCODE_VOLUME_UP || k == KeyEvent.KEYCODE_VOLUME_DOWN) && s != null && s.connected
                && (s.state.equals("playing") || s.state.equals("paused") || s.mirroring != null)) {
            if (e.getAction() == KeyEvent.ACTION_DOWN)
                s.command("/volume", "&d=" + (k == KeyEvent.KEYCODE_VOLUME_UP ? 1 : -1));
            return true;
        }
        return super.dispatchKeyEvent(e);
    }

    @Override protected void onResume() {
        super.onResume();
        startService(new Intent(this, CastService.class));
        ui.post(refresh);
    }

    @Override protected void onPause() { super.onPause(); ui.removeCallbacks(refresh); }

    @Override protected void onDestroy() {
        super.onDestroy();
        thumbs.shutdownNow();
        if (current == this) current = null;
    }

    private CastService svc() { return CastService.instance; }

    private int dp(float v) { return Ui.dp(this, v); }

    // ---- building blocks ----
    private void build() {
        accent = Color.parseColor(prefs.getString("accent2", ACCENTS[0]));
        shownIcon = "";
        shownArt = "-";
        getWindow().setStatusBarColor(0xFF1D1B33);
        getWindow().setNavigationBarColor(Ui.BG);
        FrameLayout frame = new FrameLayout(this);
        frame.setBackground(new Ui.Backdrop(accent));
        LinearLayout screen = new LinearLayout(this);
        screen.setOrientation(LinearLayout.VERTICAL);
        frame.addView(screen);
        dashboard = screen;

        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(dp(20), dp(18), dp(20), dp(6));
        head.addView(Ui.text(this, "Modern Cast", 24, Ui.TEXT, true), new LinearLayout.LayoutParams(0, -2, 1));
        chip = Ui.text(this, "Add TV", 13, Ui.TEXT, true);
        chip.setPadding(dp(14), dp(9), dp(14), dp(9));
        chip.setBackground(Ui.press(Ui.box(this, 0x17FFFFFF, 30)));
        chip.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { openSetup(); } });
        head.addView(chip);
        screen.addView(head);

        body = new FrameLayout(this);
        screen.addView(body, new LinearLayout.LayoutParams(-1, 0, 1));
        for (int i = 0; i < 2; i++) {
            pages[i] = new ScrollView(this);
            page = new LinearLayout(this);
            page.setOrientation(LinearLayout.VERTICAL);
            page.setPadding(dp(16), dp(8), dp(16), dp(20));
            pages[i].addView(page);
            body.addView(pages[i]);
            if (i == 0) home(); else player();
        }
        miniPlayer(screen);

        FrameLayout bar = new FrameLayout(this);
        LinearLayout nav = new LinearLayout(this);
        nav.setBackground(Ui.box(this, Ui.CARD, 32));
        String[] names = { "Home", "", "Settings" };
        for (int i = 0; i < 3; i++) {
            final int n = i;
            tabs[i] = Ui.text(this, names[i], 11, Ui.MUTED, true);
            tabs[i].setGravity(Gravity.CENTER);
            if (i != 1) tabs[i].setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) { if (n == 0) show(0); else if (svc() != null) settings(); }
            });
            nav.addView(tabs[i], new LinearLayout.LayoutParams(0, -1, 1));
        }
        tabs[2].setCompoundDrawables(null, new Ui.Icon(this, "tune", Ui.MUTED, 22), null, null);
        tabs[2].setPadding(0, dp(9), 0, dp(7));
        tabs[0].setPadding(0, dp(9), 0, dp(7));
        Ui.lift(nav, 6);
        bar.addView(nav, new FrameLayout.LayoutParams(-1, dp(62), Gravity.BOTTOM));
        ImageButton cast = new ImageButton(this);
        cast.setContentDescription("Now casting");
        cast.setImageDrawable(new Ui.Icon(this, "cast", Color.WHITE, 30));
        cast.setBackground(Ui.press(Ui.glow(this, accent, 36)));
        cast.setElevation(dp(8));
        cast.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { show(1); } });
        bar.addView(cast, new FrameLayout.LayoutParams(dp(72), dp(72), Gravity.TOP | Gravity.CENTER_HORIZONTAL));
        LinearLayout.LayoutParams np = new LinearLayout.LayoutParams(-1, dp(84));
        np.setMargins(dp(20), dp(4), dp(20), dp(12));
        screen.addView(bar, np);

        setup = new LinearLayout(this);
        setup.setOrientation(LinearLayout.VERTICAL);
        setup.setClickable(true);
        setup.setBackground(new Ui.Backdrop(accent));
        setup.setVisibility(svc() != null && svc().connected ? View.GONE : View.VISIBLE);
        step = 0;
        frame.addView(setup);
        setContentView(frame);
        frameRoot = frame;
        settingsPage = null;
        show(tab);
        // drawn straight away, so the dashboard never flashes first
        if (setup.getVisibility() == View.VISIBLE) {
            dashboard.setVisibility(View.INVISIBLE);
            setStep(1);
        }
    }

    private void miniPlayer(LinearLayout screen) {
        mini = new LinearLayout(this);
        mini.setGravity(Gravity.CENTER_VERTICAL);
        mini.setPadding(dp(10), dp(8), dp(10), dp(8));
        mini.setBackground(Ui.press(Ui.box(this, Ui.RAISED, 22)));
        miniArt = new ImageView(this);
        miniArt.setClipToOutline(true);
        mini.addView(miniArt, new LinearLayout.LayoutParams(dp(46), dp(46)));
        LinearLayout words = new LinearLayout(this);
        words.setOrientation(LinearLayout.VERTICAL);
        words.setPadding(dp(12), 0, dp(8), 0);
        miniName = Ui.text(this, "", 14, Ui.TEXT, true);
        miniName.setSingleLine();
        miniName.setEllipsize(TextUtils.TruncateAt.END);
        words.addView(miniName);
        miniState = Ui.text(this, "", 12, Ui.MUTED, false);
        words.addView(miniState);
        mini.addView(words, new LinearLayout.LayoutParams(0, -2, 1));
        miniPlay = new ImageButton(this);
        miniPlay.setContentDescription("Play or pause");
        miniPlay.setBackground(Ui.press(Ui.glow(this, accent, 23)));
        mini.addView(miniPlay, new LinearLayout.LayoutParams(dp(46), dp(46)));
        click(miniPlay, toggle());
        mini.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { show(1); } });
        mini.setVisibility(View.GONE);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.setMargins(dp(16), dp(4), dp(16), 0);
        Ui.lift(mini, 8);
        screen.addView(mini, p);
    }

    private Runnable toggle() {
        return new Runnable() { public void run() {
            CastService s = svc();
            if (s.state.equals("playing")) s.command("/pause", "");
            else if (s.state.equals("paused")) s.command("/resume", "");
            else if (!s.queue.isEmpty()) s.play(Math.max(0, s.index));
        } };
    }

    private void show(int n) {
        tab = n;
        for (int i = 0; i < 2; i++) pages[i].setVisibility(i == n ? View.VISIBLE : View.GONE);
        pages[n].setAlpha(0);
        pages[n].setTranslationX(n == 1 ? dp(60) : -dp(60));
        pages[n].animate().alpha(1).translationX(0).setDuration(260)
                .setInterpolator(new android.view.animation.DecelerateInterpolator());
        if (pages[n].getChildCount() > 0) enter((android.view.ViewGroup) pages[n].getChildAt(0));
        int c = n == 0 ? accent : Ui.MUTED;
        tabs[0].setTextColor(c);
        tabs[0].setCompoundDrawables(null, new Ui.Icon(this, "home", c, 22), null, null);
    }

    /** Items rise in one after another. */
    private void enter(android.view.ViewGroup group) {
        for (int i = 0; i < group.getChildCount(); i++) {
            View v = group.getChildAt(i);
            v.animate().cancel();
            v.setAlpha(0);
            v.setTranslationY(dp(24));
            v.animate().alpha(1).translationY(0).setStartDelay(Math.min(i, 8) * 45).setDuration(280);
        }
    }

    /** Sinks slightly under the finger, with a small tick. */
    private void touchable(View v) {
        v.setOnTouchListener(new View.OnTouchListener() {
            public boolean onTouch(View x, MotionEvent e) {
                if (e.getAction() == MotionEvent.ACTION_DOWN) x.animate().scaleX(.96f).scaleY(.96f).setDuration(80)
                        .setStartDelay(0);
                else if (e.getAction() == MotionEvent.ACTION_UP || e.getAction() == MotionEvent.ACTION_CANCEL)
                    x.animate().scaleX(1).scaleY(1).setDuration(140).setStartDelay(0);
                return false;
            }
        });
    }

    private LinearLayout card() {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setBackground(Ui.box(this, Ui.CARD, 22));
        c.setPadding(dp(16), dp(16), dp(16), dp(16));
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.setMargins(0, 0, 0, dp(14));
        Ui.lift(c, 6);
        page.addView(c, p);
        return c;
    }

    private void heading(String s) {
        TextView t = Ui.text(this, s, 15, Ui.TEXT, true);
        t.setPadding(dp(4), dp(8), 0, dp(10));
        page.addView(t);
    }

    private void click(View v, final Runnable action) {
        touchable(v);
        v.setOnClickListener(new View.OnClickListener() {
            public void onClick(View x) {
                x.performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP);
                if (svc() != null) action.run();
            }
        });
    }

    private Button button(LinearLayout row, String s, boolean primary, Runnable action) {
        Button b = new Button(this);
        b.setText(s);
        b.setAllCaps(false);
        b.setTextSize(15);
        b.setTextColor(Ui.TEXT);
        b.setStateListAnimator(null);
        b.setBackground(Ui.press(primary ? Ui.glow(this, accent, 14) : Ui.box(this, Ui.RAISED, 14)));
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, dp(50), 1);
        p.setMargins(dp(4), dp(4), dp(4), dp(4));
        Ui.lift(b, 4);
        row.addView(b, p);
        click(b, action);
        return b;
    }

    private ImageButton round(LinearLayout row, String icon, String description, int size, boolean primary,
                              Runnable action) {
        ImageButton b = new ImageButton(this);
        b.setImageDrawable(new Ui.Icon(this, icon, Ui.TEXT, size * .42f));
        b.setContentDescription(description);
        b.setBackground(Ui.press(primary ? Ui.glow(this, accent, size / 2f) : Ui.box(this, Ui.RAISED, size / 2f)));
        FrameLayout cell = new FrameLayout(this);
        cell.addView(b, new FrameLayout.LayoutParams(dp(size), dp(size), Gravity.CENTER));
        row.addView(cell, new LinearLayout.LayoutParams(0, -2, 1));
        click(b, action);
        return b;
    }

    private void tile(LinearLayout row, String icon, String name, String sub, Runnable action) {
        LinearLayout t = new LinearLayout(this);
        t.setOrientation(LinearLayout.VERTICAL);
        t.setPadding(dp(16), dp(16), dp(16), dp(16));
        t.setBackground(Ui.press(Ui.box(this, Ui.CARD, 22)));
        ImageView i = new ImageView(this);
        i.setImageDrawable(new Ui.Icon(this, icon, Color.WHITE, 24));
        i.setPadding(dp(10), dp(10), dp(10), dp(10));
        i.setBackground(Ui.glow(this, accent, 14));
        t.addView(i, new LinearLayout.LayoutParams(dp(44), dp(44)));
        TextView n = Ui.text(this, name, 16, Ui.TEXT, true);
        n.setPadding(0, dp(12), 0, 0);
        t.addView(n);
        t.addView(Ui.text(this, sub, 12, Ui.MUTED, false));
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, -2, 1);
        p.setMargins(dp(5), dp(5), dp(5), dp(5));
        Ui.lift(t, 6);
        row.addView(t, p);
        click(t, action);
    }

    private EditText field(LinearLayout row, String hint, String value, float weight, int inputType) {
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setText(value);
        e.setSingleLine();
        e.setInputType(inputType);
        e.setTextColor(Ui.TEXT);
        e.setHintTextColor(Ui.MUTED);
        e.setBackground(Ui.box(this, Ui.RAISED, 14));
        e.setPadding(dp(14), 0, dp(14), 0);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, dp(50), weight);
        p.setMargins(dp(4), dp(4), dp(4), dp(4));
        row.addView(e, p);
        return e;
    }

    // ---- pages ----
    private void home() {
        TextView ask = Ui.text(this, "What would you like\non the big screen?", 26, Ui.TEXT, true);
        ask.setPadding(dp(4), dp(6), 0, dp(18));
        page.addView(ask);

        FrameLayout hero = new FrameLayout(this);
        hero.setBackground(Ui.press(Ui.glow(this, accent, 28)));
        ImageView picture = new ImageView(this);
        picture.setImageDrawable(new Ui.Art(accent));
        hero.addView(picture, new FrameLayout.LayoutParams(dp(170), -1, Gravity.RIGHT));
        LinearLayout words = new LinearLayout(this);
        words.setOrientation(LinearLayout.VERTICAL);
        words.addView(Ui.text(this, "Movies", 28, Color.WHITE, true));
        words.addView(Ui.text(this, "Watch on your TV", 13, 0xE6FFFFFF, false));
        FrameLayout.LayoutParams wp = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.LEFT);
        wp.setMargins(dp(20), 0, 0, dp(18));
        hero.addView(words, wp);
        LinearLayout.LayoutParams hp = new LinearLayout.LayoutParams(-1, dp(180));
        hp.setMargins(dp(4), 0, dp(4), dp(6));
        Ui.lift(hero, 10);
        page.addView(hero, hp);
        click(hero, pick("video/*", 1));

        LinearLayout live = new LinearLayout(this);
        live.setGravity(Gravity.CENTER_VERTICAL);
        live.setPadding(dp(16), dp(14), dp(16), dp(14));
        live.setBackground(Ui.press(Ui.box(this, Ui.CARD, 22)));
        ImageView li = new ImageView(this);
        li.setImageDrawable(new Ui.Icon(this, "tv", Color.WHITE, 24));
        li.setScaleType(ImageView.ScaleType.CENTER);
        li.setBackground(Ui.glow(this, accent, 14));
        live.addView(li, new LinearLayout.LayoutParams(dp(46), dp(46)));
        LinearLayout lw = new LinearLayout(this);
        lw.setOrientation(LinearLayout.VERTICAL);
        lw.setPadding(dp(14), 0, 0, 0);
        lw.addView(Ui.text(this, "Screen mirroring", 16, Ui.TEXT, true));
        mirrorText = Ui.text(this, "Show your phone screen live", 12, Ui.MUTED, false);
        lw.addView(mirrorText);
        live.addView(lw, new LinearLayout.LayoutParams(0, -2, 1));
        ImageView go = new ImageView(this);
        go.setImageDrawable(new Ui.Icon(this, "chevron", Ui.MUTED, 20));
        live.addView(go);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.setMargins(dp(4), dp(4), dp(4), dp(4));
        Ui.lift(live, 6);
        page.addView(live, lp);
        click(live, new Runnable() { public void run() {
            if (svc().mirroring == null) mirror();
        } });

        livePanel = new LinearLayout(this);
        livePanel.setOrientation(LinearLayout.VERTICAL);
        livePanel.setPadding(dp(16), dp(6), dp(16), dp(8));
        livePanel.setBackground(Ui.box(this, Ui.CARD, 22));
        livePanel.setVisibility(View.GONE);
        LinearLayout.LayoutParams pp = new LinearLayout.LayoutParams(-1, -2);
        pp.setMargins(dp(4), dp(6), dp(4), 0);
        page.addView(livePanel, pp);

        stopLive = Ui.text(this, "\u25A0  Stop Live Screen Casting", 14, Color.WHITE, true);
        stopLive.setGravity(Gravity.CENTER);
        stopLive.setPadding(dp(20), 0, dp(20), 0);
        stopLive.setBackground(Ui.press(Ui.glow(this, 0xFFE5484D, 22)));
        stopLive.setVisibility(View.GONE);
        LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(-2, dp(44));
        sl.gravity = Gravity.CENTER_HORIZONTAL;
        sl.setMargins(0, dp(6), 0, dp(6));
        page.addView(stopLive, sl);
        click(stopLive, new Runnable() { public void run() { svc().stopMirror(); } });

        LinearLayout r = new LinearLayout(this);
        page.addView(r);
        tile(r, "photo", "Photos", "Show your memories", pick("image/*", 2));
        tile(r, "music", "Music", "Play your songs", pick("audio/*", 3));

    }

    // ---- connecting: find, PIN, done (step 4 is typing the address) ----
    private void openSetup() {
        if (svc() == null) return;
        closeSettings();
        changingTv = svc().connected;
        setup.setVisibility(View.VISIBLE);
        dashboard.setVisibility(View.INVISIBLE);
        setStep(1);
    }

    private void closeSetup() {
        setup.setVisibility(View.GONE);
        dashboard.setVisibility(View.VISIBLE);
        step = 0;
    }

    private void useTv(String ip, String name) {
        CastService s = svc();
        boolean known = ip.equals(prefs.getString("ip", "")) && prefs.getString("pin", "").length() == 6;
        prefs.edit().putString("ip", ip).putString("tvname", name).apply();
        if (known) {
            changingTv = false;
            autoTried = true; // shows progress or the reason it failed
            s.connect();
        } else setStep(2);
    }

    @Override public void onBackPressed() {
        if (settingsPage != null) closeSettings();
        else if (setup.getVisibility() == View.VISIBLE) {
            if (svc() != null && svc().connected) closeSetup();
            else if (step > 1) setStep(1);
            else super.onBackPressed();
        } else if (tab != 0) show(0);
        else super.onBackPressed();
    }

    private void setStep(int n) {
        step = n;
        typed = "";
        autoTried = false;
        searchedAt = System.currentTimeMillis();
        radar = null;
        setup.removeAllViews();
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        setupBody = new LinearLayout(this);
        setupBody.setOrientation(LinearLayout.VERTICAL);
        setupBody.setPadding(dp(24), dp(16), dp(24), dp(24));
        scroll.addView(setupBody);
        setup.addView(scroll);

        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        ImageView logo = new ImageView(this);
        logo.setImageResource(R.drawable.icon);
        header.addView(logo, new LinearLayout.LayoutParams(dp(36), dp(36)));
        TextView appName = Ui.text(this, "Modern Cast", 20, Ui.TEXT, true);
        appName.setPadding(dp(12), 0, 0, 0);
        header.addView(appName, new LinearLayout.LayoutParams(0, -2, 1));
        setupBody.addView(header, new LinearLayout.LayoutParams(-1, dp(52)));

        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        int at = n == 4 ? 1 : n;
        for (int i = 1; i <= 3; i++) {
            View bar = new View(this);
            bar.setBackground(i <= at ? Ui.glow(this, accent, 3) : Ui.box(this, 0x1FFFFFFF, 3));
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, dp(6), 1);
            p.setMargins(0, 0, dp(6), 0);
            top.addView(bar, p);
        }
        TextView close = Ui.text(this, "\u2715", 20, Ui.TEXT, false);
        close.setGravity(Gravity.CENTER);
        close.setContentDescription("Close");
        close.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { closeSetup(); } });
        // closing is only possible while a TV is already connected
        close.setVisibility(svc() != null && svc().connected ? View.VISIBLE : View.GONE);
        header.addView(close, new LinearLayout.LayoutParams(dp(44), dp(44)));
        setupBody.addView(top);

        String[] titles = { "Find your TV", "Enter the PIN", "You're all set", "TV address" };
        String[] texts = { "Open Modern Cast on the TV, then tap it on the radar.",
                "The 6 digit code on your TV screen.", "Pick a movie, a song or mirror your screen.",
                "It's at the bottom of the TV screen." };
        TextView title = Ui.text(this, titles[n - 1], 28, Ui.TEXT, true);
        title.setPadding(0, dp(12), 0, dp(6));
        setupBody.addView(title);
        setupBody.addView(Ui.text(this, texts[n - 1], 15, Ui.MUTED, false));

        if (n == 1 || n == 3) {
            radar = new Radar(this, accent);
            radar.done = n == 3;
            radar.pick = new Radar.Pick() {
                public void picked(String ip, String name) { setupButton.setText("Connect TV"); setupButton.setAlpha(1); }
            };
            setupBody.addView(radar, new LinearLayout.LayoutParams(-1, dp(n == 1 ? 300 : 230)));
        }
        if (n == 2 || n == 4) keypad(n == 2);
        setupNote = Ui.text(this, "", 14, Ui.MUTED, false);
        setupNote.setGravity(Gravity.CENTER);
        setupNote.setPadding(0, dp(10), 0, dp(10));
        setupBody.addView(setupNote, new LinearLayout.LayoutParams(-1, -2));
        LinearLayout r = new LinearLayout(this);
        setupBody.addView(r);
        String[] labels = { "Searching...", "Connect", "Start casting", "Continue" };
        setupButton = button(r, labels[n - 1], true, new Runnable() { public void run() { next(); } });
        if (n == 1) link("Type the TV address instead", new Runnable() { public void run() { setStep(4); } });
        if (n == 2) link("Choose a different TV", new Runnable() { public void run() { setStep(1); } });
        enter(setupBody);
        waitingSince = System.currentTimeMillis();
        if (n == 1) {
            setupButton.setAlpha(.6f);
            if (svc() != null) svc().find();
        }
    }

    private void next() {
        if (step == 1) {
            String ip = radar.selected, name = svc().tvs.get(ip);
            if (name != null) useTv(ip, name);
        } else if (step == 2) {
            if (typed.length() < 6) { setupNote.setText("Enter all 6 digits"); return; }
            prefs.edit().putString("pin", typed).apply();
            tvCrashShown = false;
            svc().connect();
        } else if (step == 4) {
            if (!typed.matches("(\\d{1,3}\\.){3}\\d{1,3}")) {
                setupNote.setText("It looks like 192.168.1.5");
                return;
            }
            prefs.edit().putString("ip", typed).putString("tvname", "My TV").apply();
            setStep(2);
        } else closeSetup();
    }

    /** Our own number pad, so no system keyboard covers the screen. */
    private void keypad(final boolean isPin) {
        final TextView[] boxes = new TextView[6];
        final TextView address = Ui.text(this, "", 30, Ui.TEXT, true);
        LinearLayout shown = new LinearLayout(this);
        shown.setPadding(0, dp(20), 0, dp(14));
        if (isPin) for (int i = 0; i < 6; i++) {
            boxes[i] = Ui.text(this, "", 26, Ui.TEXT, true);
            boxes[i].setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, dp(58), 1);
            p.setMargins(0, 0, dp(i == 2 ? 14 : 0), 0);
            shown.addView(boxes[i], p);
        }
        else {
            address.setGravity(Gravity.CENTER);
            address.setBackground(Ui.box(this, 0x17FFFFFF, 18));
            shown.addView(address, new LinearLayout.LayoutParams(-1, dp(68)));
        }
        if (isPin) {
            android.graphics.drawable.GradientDrawable ring = Ui.box(this, 0x1FFFFFFF, 40);
            ring.setStroke(dp(2), accent);
            shown.setPadding(dp(18), dp(8), dp(18), dp(8));
            shown.setBackground(ring);
            Ui.lift(shown, 8);
            LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(-1, -2);
            sp.setMargins(0, dp(20), 0, dp(16));
            setupBody.addView(shown, sp);
        } else setupBody.addView(shown);
        final Runnable draw = new Runnable() { public void run() {
            if (isPin) for (int i = 0; i < 6; i++) {
                boxes[i].setText(i < typed.length() ? typed.substring(i, i + 1) : "\u2022");
                boxes[i].setTextColor(i < typed.length() ? Ui.TEXT : i == typed.length() ? accent : 0x40FFFFFF);
            }
            else {
                address.setText(typed.length() == 0 ? "192.168.\u2022.\u2022" : typed);
                address.setTextColor(typed.length() == 0 ? 0x55FFFFFF : Ui.TEXT);
            }
        } };
        draw.run();
        String[] keys = { "1", "2", "3", "4", "5", "6", "7", "8", "9", isPin ? "" : ".", "0", "\u232B" };
        LinearLayout row = null;
        for (int i = 0; i < 12; i++) {
            if (i % 3 == 0) {
                row = new LinearLayout(this);
                setupBody.addView(row);
            }
            final String key = keys[i];
            TextView k = Ui.text(this, key, 24, Ui.TEXT, true);
            k.setGravity(Gravity.CENTER);
            if (key.length() > 0) {
                k.setBackground(Ui.press(Ui.box(this, 0x12FFFFFF, 28)));
                touchable(k);
            }
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, dp(56), 1);
            p.setMargins(dp(5), dp(4), dp(5), dp(4));
            row.addView(k, p);
            if (key.equals("\u232B")) k.setContentDescription("Delete");
            if (key.length() > 0) k.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    v.performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP);
                    if (key.equals("\u232B")) { if (typed.length() > 0) typed = typed.substring(0, typed.length() - 1); }
                    else if (typed.length() < (isPin ? 6 : 15)) typed += key;
                    draw.run();
                }
            });
        }
    }

    private void link(String s, Runnable action) {
        TextView t = Ui.text(this, s, 14, Ui.MUTED, true);
        t.setGravity(Gravity.CENTER);
        t.setPadding(0, dp(12), 0, dp(4));
        setupBody.addView(t, new LinearLayout.LayoutParams(-1, -2));
        click(t, action);
    }

    private void updateSetup(CastService s) {
        if (step == 1) {
            if (s.connected && !changingTv) { closeSetup(); return; } // the saved TV came back
            if (s.message.equals("Wrong PIN")) { s.message = ""; setStep(2); return; }
            if (System.currentTimeMillis() - searchedAt > 2500) {
                searchedAt = System.currentTimeMillis();
                s.find();
            }
            radar.show(s.tvs);
            String saved = prefs.getString("tvname", "");
            if (!changingTv && !s.tvs.containsKey(prefs.getString("ip", "")))
                for (Map.Entry<String, String> tv : s.tvs.entrySet())
                    if (tv.getValue().equals(saved)) prefs.edit().putString("ip", tv.getKey()).apply();
            // a TV used before connects by itself
            String last = prefs.getString("ip", "");
            if (!autoTried && !changingTv && s.tvs.containsKey(last) && prefs.getString("pin", "").length() == 6) {
                autoTried = true;
                radar.selected = last;
                s.connect();
            }
            boolean chosen = radar.selected.length() > 0;
            String label = chosen ? "Connect TV" : "Searching...";
            if (!label.contentEquals(setupButton.getText())) setupButton.setText(label);
            setupButton.setAlpha(chosen ? 1f : .6f);
            setupNote.setText(autoTried && !s.connected ? s.message
                    : s.tvs.isEmpty() && System.currentTimeMillis() - waitingSince > 15000
                    ? "Nothing yet. Check that both use the same Wi-Fi or hotspot." : "");
        } else if (step == 2) {
            setupNote.setText(s.connected || s.message.equals("Not connected")
                    ? "" : s.message);
            if (s.connected && prefs.getString("pin", "").equals(typed)) setStep(3);
        }
    }

    private void mirror() {
        if (!svc().connected) { openSetup(); return; }
        if (svc().mirroring != null) { svc().stopMirror(); return; }
        if (Build.VERSION.SDK_INT >= 29 && checkSelfPermission("android.permission.RECORD_AUDIO")
                != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[] { "android.permission.RECORD_AUDIO" }, 2);
            return;
        }
        askScreen();
    }

    private void askScreen() {
        android.media.projection.MediaProjectionManager m = (android.media.projection.MediaProjectionManager)
                getSystemService(MEDIA_PROJECTION_SERVICE);
        startActivityForResult(m.createScreenCaptureIntent(), 5);
    }

    @Override public void onRequestPermissionsResult(int code, String[] p, int[] result) {
        if (code == 2) askScreen(); // without permission the picture is still mirrored
        if (code == 3 && result.length > 0 && result[0] == android.content.pm.PackageManager.PERMISSION_GRANTED
                && svc() != null && svc().queue.size() == 1 && svc().queue.get(0).uri.equals(followAfterPermission))
            follow(svc().queue.get(0));
    }

    private void player() {
        if (spin != null) spin.cancel(); // the screen is rebuilt when the accent changes
        where = Ui.text(this, "", 13, Ui.MUTED, false);
        where.setGravity(Gravity.CENTER);
        where.setPadding(0, 0, 0, dp(14));
        page.addView(where);
        artHolder = new FrameLayout(this);
        art = new ImageView(this);
        art.setClipToOutline(true);
        artHolder.addView(art, new FrameLayout.LayoutParams(-1, dp(200), Gravity.CENTER));
        page.addView(artHolder, new LinearLayout.LayoutParams(-1, dp(250)));
        final GestureDetector gestures = new GestureDetector(this, new GestureDetector.SimpleOnGestureListener() {
            @Override public boolean onDown(MotionEvent e) { return true; }
            @Override public boolean onDoubleTap(MotionEvent e) {
                if (svc() == null || kind.equals("photo")) return true;
                boolean back = e.getX() < artHolder.getWidth() / 2f;
                int sec = prefs.getInt("skip", 10);
                svc().command("/skip", "&ms=" + (back ? -sec : sec) * 1000);
                toast((back ? "Back " : "Forward ") + sec + " seconds");
                return true;
            }
            @Override public boolean onFling(MotionEvent a, MotionEvent b, float vx, float vy) {
                if (svc() != null && Math.abs(vx) > Math.abs(vy) && Math.abs(vx) > dp(300))
                    svc().play(svc().index + (vx < 0 ? 1 : -1));
                return true;
            }
        });
        artHolder.setOnTouchListener(new View.OnTouchListener() {
            public boolean onTouch(View v, MotionEvent e) { return gestures.onTouchEvent(e); }
        });
        spin = android.animation.ObjectAnimator.ofFloat(art, "rotation", 0, 360);
        spin.setDuration(14000);
        spin.setRepeatCount(android.animation.ValueAnimator.INFINITE);
        spin.setInterpolator(new android.view.animation.LinearInterpolator());

        now = Ui.text(this, "", 20, Ui.TEXT, true);
        now.setGravity(Gravity.CENTER);
        now.setSingleLine();
        now.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        now.setPadding(dp(8), dp(18), dp(8), dp(10));
        page.addView(now);

        empty = new LinearLayout(this);
        page.addView(empty);
        button(empty, "Choose something to cast", true, new Runnable() { public void run() { show(0); } });

        controls = new LinearLayout(this);
        controls.setOrientation(LinearLayout.VERTICAL);
        page.addView(controls);

        timeline = new LinearLayout(this);
        timeline.setOrientation(LinearLayout.VERTICAL);
        controls.addView(timeline);
        seek = new SeekBar(this);
        seek.setProgressTintList(ColorStateList.valueOf(accent));
        seek.setThumbTintList(ColorStateList.valueOf(accent));
        timeline.addView(seek);
        LinearLayout r = new LinearLayout(this);
        r.setPadding(dp(14), 0, dp(14), 0);
        timeline.addView(r);
        elapsed = Ui.text(this, "0:00", 12, Ui.MUTED, false);
        r.addView(elapsed, new LinearLayout.LayoutParams(0, -2, 1));
        total = Ui.text(this, "0:00", 12, Ui.MUTED, false);
        r.addView(total);
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar s, int p, boolean user) { if (user) elapsed.setText(clock(p)); }
            public void onStartTrackingTouch(SeekBar s) { dragging = true; }
            public void onStopTrackingTouch(SeekBar s) {
                dragging = false;
                if (svc() != null) svc().command("/seek", "&ms=" + s.getProgress());
            }
        });

        r = new LinearLayout(this);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(0, dp(14), 0, dp(18));
        controls.addView(r);
        skipBack = round(r, "back", "Skip back", 46, false, new Runnable() { public void run() {
            svc().command("/skip", "&ms=" + -prefs.getInt("skip", 10) * 1000);
        } });
        round(r, "prev", "Previous", 54, false, new Runnable() { public void run() { svc().play(svc().index - 1); } });
        playPause = round(r, "play", "Play or pause", 78, true, new Runnable() { public void run() {
            if (!kind.equals("photo")) { toggle().run(); return; }
            if (prefs.getInt("slide", 5) == 0) prefs.edit().putInt("slide", 5).putBoolean("slidePaused", false).apply();
            else prefs.edit().putBoolean("slidePaused", !prefs.getBoolean("slidePaused", false)).apply();
            svc().slideChanged();
        } });
        round(r, "next", "Next", 54, false, new Runnable() { public void run() { svc().play(svc().index + 1); } });
        skipForward = round(r, "fwd", "Skip forward", 46, false, new Runnable() { public void run() {
            svc().command("/skip", "&ms=" + prefs.getInt("skip", 10) * 1000);
        } });

        chips = new LinearLayout(this);
        controls.addView(chips);

        r = new LinearLayout(this);
        r.setPadding(dp(30), dp(14), dp(30), 0);
        controls.addView(r);
        ImageButton down = round(r, "minus", "Volume down, hold to mute", 44, false, send("/volume", "&d=-1"));
        down.setOnLongClickListener(new View.OnLongClickListener() { public boolean onLongClick(View v) {
            if (svc() != null) svc().command("/volume", "&d=0");
            toast("Mute on or off");
            return true;
        } });
        round(r, "stop", "Stop", 44, false, send("/stop", ""));
        round(r, "plus", "Volume up", 44, false, send("/volume", "&d=1"));
    }

    /** Changes the player's shape and buttons to suit what is playing. */
    private void shape(String type) {
        kind = type;
        boolean none = type.length() == 0, music = type.equals("audio"), picture = type.equals("photo");
        empty.setVisibility(none ? View.VISIBLE : View.GONE);
        controls.setVisibility(none ? View.GONE : View.VISIBLE);
        timeline.setVisibility(picture ? View.GONE : View.VISIBLE);
        ((View) skipBack.getParent()).setVisibility(music || picture ? View.GONE : View.VISIBLE);
        ((View) skipForward.getParent()).setVisibility(music || picture ? View.GONE : View.VISIBLE);
        spin.cancel();
        art.setRotation(0);
        art.setLayoutParams(new FrameLayout.LayoutParams(music ? dp(230) : -1,
                music ? dp(230) : picture ? dp(250) : dp(200), Gravity.CENTER));
        art.setBackground(Ui.glow(this, accent, music ? 115 : 28));
        chips.removeAllViews();
        chipLabels.clear();
        if (none) return;
        if (picture) {
            chip("rotate", "rotate", send("/rotate", ""));
            chip("photo", "slide", cycle("slide", new int[] { 0, 3, 5, 10, 30 }, 5));
            chip("tv", "scale", nextScale());
        } else if (music) {
            chip("rotate", "repeat", cycle("repeat", new int[] { 0, 1, 2, 3 }, 0));
            chip("fwd", "speed", cycle("speed", new int[] { 100, 125, 150, 200, 50, 75 }, 100));
            chip("tune", "tone", new Runnable() { public void run() { sounds(); } });
            chip("music", "list", new Runnable() { public void run() { playlist(); } });
        } else {
            chip("subtitle", "sub", new Runnable() { public void run() { subtitles(); } });
            chip("tv", "scale", nextScale());
            chip("audio", "audio", new Runnable() { public void run() { chooseTrack(); } });
            chip("tune", "tone", new Runnable() { public void run() { sounds(); } });
            chip("video", "list", new Runnable() { public void run() { playlist(); } });
        }
    }

    private void chip(String icon, String key, Runnable action) {
        TextView t = Ui.text(this, "", 11, Ui.TEXT, true);
        t.setTag(key);
        t.setGravity(Gravity.CENTER);
        t.setSingleLine();
        t.setPadding(dp(2), dp(12), dp(2), dp(10));
        t.setCompoundDrawables(null, new Ui.Icon(this, icon, accent, 20), null, null);
        t.setCompoundDrawablePadding(dp(6));
        t.setBackground(Ui.press(Ui.box(this, 0x12FFFFFF, 18)));
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, -2, 1);
        p.setMargins(dp(4), 0, dp(4), 0);
        chips.addView(t, p);
        chipLabels.add(t);
        click(t, action);
    }

    private void labelChips() {
        String s = prefs.getString("scale", "fit");
        int slide = prefs.getInt("slide", 5), speed = prefs.getInt("speed", 100);
        for (TextView t : chipLabels) {
            String k = (String) t.getTag();
            t.setText(k.equals("rotate") ? "Rotate"
                    : k.equals("slide") ? (slide == 0 ? "Slideshow off" : "Every " + slide + " s")
                    : k.equals("scale") ? FIT_NAMES[indexOfText(s)]
                    : k.equals("tone") ? "Sound"
                    : k.equals("repeat") ? REPEAT[prefs.getInt("repeat", 0)]
                    : k.equals("speed") ? (speed % 100 == 0 ? speed / 100 + "x" : speed / 100f + "x")
                    : k.equals("sub") ? "Subtitles" : k.equals("audio") ? "Audio" : "Playlist");
        }
    }

    private Runnable cycle(final String key, final int[] values, final int def) {
        return new Runnable() { public void run() {
            prefs.edit().putInt(key, values[(indexOf(values, prefs.getInt(key, def)) + 1) % values.length]).apply();
            if (key.equals("slide")) prefs.edit().putBoolean("slidePaused", false).apply();
            svc().settingsChanged();
            labelChips();
        } };
    }

    private Runnable nextScale() {
        return new Runnable() { public void run() {
            String s = prefs.getString("scale", "fit");
            prefs.edit().putString("scale", FITS[(indexOfText(s) + 1) % FITS.length]).apply();
            svc().settingsChanged();
            labelChips();
        } };
    }

    // ---- panels that slide up from the bottom ----
    private Dialog sheet(String title) {
        final Dialog d = new Dialog(this);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        ScrollView scroll = new ScrollView(this);
        scroll.setBackground(Ui.box(this, Ui.CARD, 28));
        page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(dp(16), dp(18), dp(16), dp(20));
        scroll.addView(page);
        TextView t = Ui.text(this, title, 20, Ui.TEXT, true);
        t.setPadding(dp(4), 0, 0, dp(12));
        page.addView(t);
        d.setContentView(scroll);
        Window w = d.getWindow();
        w.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT));
        w.setGravity(Gravity.BOTTOM);
        w.setWindowAnimations(android.R.style.Animation_InputMethod);
        d.show();
        w.setLayout(-1, -2);
        return d;
    }

    private void settings() {
        if (settingsPage != null) return;
        ScrollView scroll = new ScrollView(this);
        scroll.setBackground(new Ui.Backdrop(accent));
        scroll.setClickable(true);
        page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(dp(18), dp(14), dp(18), dp(30));
        scroll.addView(page);
        settingsPage = scroll;

        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView back = Ui.text(this, "\u2190", 26, Ui.TEXT, false);
        back.setGravity(Gravity.CENTER);
        back.setContentDescription("Back");
        back.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { closeSettings(); } });
        head.addView(back, new LinearLayout.LayoutParams(dp(48), dp(48)));
        head.addView(Ui.text(this, "Settings", 26, Ui.TEXT, true));
        page.addView(head);

        heading("Your TV");
        LinearLayout c = card();
        value(row(c, prefs.getString("tvname", "My TV"), new Runnable() { public void run() {
            closeSettings();
            openSetup();
        } }), "Change");

        heading("Playback");
        c = card();
        fitChoices(c);
        choices(c, "Speed", "speed", new int[] { 50, 75, 100, 125, 150, 200 },
                new String[] { "0.5x", "0.75x", "1x", "1.25x", "1.5x", "2x" }, 100);
        choices(c, "When a file ends", "repeat", new int[] { 0, 1, 2, 3 },
                new String[] { "Next", "Repeat one", "Repeat all", "Stop" }, 0);
        choices(c, "Photo slideshow", "slide", new int[] { 0, 3, 5, 10, 30 },
                new String[] { "Off", "3 s", "5 s", "10 s", "30 s" }, 5);
        choices(c, "Photo transition", new String[] { "Fade", "Slide", "Zoom", "None" },
                Math.max(0, Arrays.asList("fade", "slide", "zoom", "none").indexOf(prefs.getString("trans", "fade"))),
                new Pick() { public void at(int i) {
                    prefs.edit().putString("trans", new String[] { "fade", "slide", "zoom", "none" }[i]).apply();
                } });
        choices(c, "Play the rest of the folder", "follow", new int[] { 0, 1 }, new String[] { "Off", "On" }, 0);
        choices(c, "Skip buttons", "skip", new int[] { 5, 10, 15, 30, 60 },
                new String[] { "5 s", "10 s", "15 s", "30 s", "60 s" }, 10);
        long left = svc() == null || svc().sleepAt == 0 ? 0 : (svc().sleepAt - System.currentTimeMillis()) / 60000 + 1;
        choices(c, left > 0 ? "Sleep timer (" + left + " min left)" : "Sleep timer",
                new String[] { "Off", "15 min", "30 min", "60 min", "90 min" }, left > 0 ? -1 : 0,
                new Pick() { public void at(int i) {
                    int min = new int[] { 0, 15, 30, 60, 90 }[i];
                    if (svc() != null) svc().sleepAt = min == 0 ? 0 : System.currentTimeMillis() + min * 60000L;
                } });
        qualityChoices(c);
        choices(c, "Buffer ahead (fewer pauses, from the next file)", "buffer", new int[] { 0, 1 },
                new String[] { "Off", "On" }, 0);

        heading("Sound");
        c = card();
        soundChoices(c);
        Switch title = new Switch(this);
        title.setText("Show the title on TV");
        title.setTextColor(Ui.TEXT);
        title.setTextSize(15);
        title.setMinHeight(dp(50));
        title.setThumbTintList(ColorStateList.valueOf(accent));
        title.setChecked(prefs.getInt("title", 1) == 1);
        title.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            public void onCheckedChanged(CompoundButton b, boolean on) {
                prefs.edit().putInt("title", on ? 1 : 0).apply();
                if (svc() != null) svc().settingsChanged();
            }
        });
        c.addView(title);

        heading("Subtitles");
        c = card();
        choices(c, "Size", "subsize", new int[] { 22, 30, 40, 52 },
                new String[] { "Small", "Medium", "Large", "Huge" }, 30);
        choices(c, "Colour", "subyellow", new int[] { 0, 1 }, new String[] { "White", "Yellow" }, 0);
        choices(c, "Timing", "subdelay", new int[] { -2000, -1000, -500, 0, 500, 1000, 2000 },
                new String[] { "-2 s", "-1 s", "-0.5 s", "0", "+0.5 s", "+1 s", "+2 s" }, 0);

        heading("Appearance");
        c = card();
        LinearLayout dots = new LinearLayout(this);
        for (final String a : ACCENTS) {
            FrameLayout cell = new FrameLayout(this);
            View dot = new View(this);
            android.graphics.drawable.GradientDrawable g = Ui.glow(this, Color.parseColor(a), 20);
            if (a.equals(prefs.getString("accent2", ACCENTS[0]))) g.setStroke(dp(3), Color.WHITE);
            dot.setBackground(g);
            dot.setContentDescription("Accent colour " + a);
            Ui.lift(dot, 4);
            cell.addView(dot, new FrameLayout.LayoutParams(dp(40), dp(40), Gravity.CENTER));
            dots.addView(cell, new LinearLayout.LayoutParams(0, dp(52), 1));
            click(dot, new Runnable() { public void run() {
                prefs.edit().putString("accent2", a).apply();
                svc().settingsChanged();
                build();
                settings();
                settingsPage.animate().cancel();
                settingsPage.setTranslationX(0);
            } });
        }
        c.addView(dots);

        heading("About");
        c = card();
        value(row(c, "Privacy policy", new Runnable() { public void run() {
            dialog("Privacy policy", "Modern Cast does not collect or send personal data to the developer or "
                    + "anyone else.\n\nFiles you pick go only to the TV you connect to, over your local network."
                    + "\nIf folder playback is on, the other files of that folder are looked up on this phone."
                    + "\n\nThe TV address, PIN, settings and crash details stay on your devices. There are no ads, "
                    + "accounts or analytics. Uninstalling removes the data.");
        } }), "Read");
        value(row(c, "Close TV and phone app", new Runnable() { public void run() {
            svc().command("/quit", "");
            ui.postDelayed(new Runnable() { public void run() {
                stopService(new Intent(MainActivity.this, CastService.class));
                finish();
            } }, 1000);
        } }), "Quit");

        frameRoot.addView(scroll);
        scroll.setTranslationX(getResources().getDisplayMetrics().widthPixels);
        scroll.animate().translationX(0).setDuration(300)
                .setInterpolator(new android.view.animation.DecelerateInterpolator());
    }

    private void closeSettings() {
        final View v = settingsPage;
        if (v == null) return;
        settingsPage = null;
        v.animate().translationX(v.getWidth()).setDuration(240).withEndAction(new Runnable() {
            public void run() { frameRoot.removeView(v); }
        });
    }

    private interface Pick { void at(int index); }

    private static int indexOfText(String scale) { return Math.max(0, Arrays.asList(FITS).indexOf(scale)); }

    private void choices(LinearLayout card, String name, final String key, final int[] values, String[] names, int def) {
        choices(card, name, names, indexOf(values, prefs.getInt(key, def)), new Pick() {
            public void at(int i) { prefs.edit().putInt(key, values[i]).apply(); }
        });
    }

    /** Every choice on show: one tap picks it. */
    private void choices(LinearLayout card, String name, String[] names, int selected, final Pick pick) {
        TextView t = Ui.text(this, name, 13, Ui.MUTED, false);
        t.setPadding(0, dp(8), 0, dp(6));
        card.addView(t);
        HorizontalScrollView scroll = new HorizontalScrollView(this);
        scroll.setHorizontalScrollBarEnabled(false);
        LinearLayout r = new LinearLayout(this);
        scroll.addView(r);
        final TextView[] pills = new TextView[names.length];
        for (int i = 0; i < names.length; i++) {
            final int n = i;
            pills[i] = Ui.text(this, names[i], 14, Ui.TEXT, true);
            pills[i].setGravity(Gravity.CENTER);
            pills[i].setPadding(dp(16), 0, dp(16), 0);
            pills[i].setMinWidth(dp(56));
            pills[i].setBackground(i == selected ? Ui.glow(this, accent, 20) : Ui.box(this, 0x14FFFFFF, 20));
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-2, dp(40));
            p.setMargins(0, 0, dp(8), dp(6));
            r.addView(pills[i], p);
            click(pills[i], new Runnable() { public void run() {
                pick.at(n);
                for (int k = 0; k < pills.length; k++)
                    pills[k].setBackground(k == n ? Ui.glow(MainActivity.this, accent, 20)
                            : Ui.box(MainActivity.this, 0x14FFFFFF, 20));
                svc().settingsChanged();
                labelChips();
            } });
        }
        card.addView(scroll);
    }

    private void fitChoices(LinearLayout card) {
        choices(card, "Screen fit", FIT_NAMES, indexOfText(prefs.getString("scale", "fit")), new Pick() {
            public void at(int i) { prefs.edit().putString("scale", FITS[i]).apply(); }
        });
    }

    private void qualityChoices(LinearLayout card) {
        choices(card, "Screen casting quality", "quality", new int[] { 0, 1, 2 },
                new String[] { "Smooth", "Medium", "Sharp" }, 1);
    }

    private void soundChoices(LinearLayout card) {
        String[] levels = { "Off", "Low", "Medium", "High" }, tone = { "-2", "-1", "0", "+1", "+2" };
        int[] four = { 0, 1, 2, 3 }, five = { -2, -1, 0, 1, 2 };
        choices(card, "Voice boost", "voice", four, levels, 0);
        choices(card, "Soften sudden loud sounds", "tame", new int[] { 0, 1 }, new String[] { "Off", "On" }, 0);
        choices(card, "Bass", "bass", five, tone, 0);
        choices(card, "Treble", "treble", five, tone, 0);
        choices(card, "Extra volume", "boost", four, levels, 0);
    }

    private void sounds() {
        sheet("Sound");
        soundChoices(page);
    }

    private void playlist() {
        final Dialog d = sheet("Playlist");
        queueBox = new LinearLayout(this);
        queueBox.setOrientation(LinearLayout.VERTICAL);
        page.addView(queueBox);
        showQueue(svc(), d);
        LinearLayout r = new LinearLayout(this);
        page.addView(r);
        button(r, "Shuffle", false, new Runnable() { public void run() {
            CastService s = svc();
            // what is playing stays first
            List<CastService.Item> rest = new ArrayList<CastService.Item>(s.queue);
            CastService.Item playing = s.index >= 0 && s.index < rest.size() ? rest.remove(s.index) : null;
            Collections.shuffle(rest);
            if (playing != null) rest.add(0, playing);
            s.queue.clear();
            s.queue.addAll(rest);
            s.index = playing == null ? -1 : 0;
            queueBox.removeAllViews();
            showQueue(s, d);
        } });
        button(r, "Clear playlist", false, new Runnable() { public void run() {
            svc().queue.clear();
            svc().index = -1;
            svc().command("/stop", "");
            d.dismiss();
        } });
    }

    private TextView row(LinearLayout card, String name, Runnable action) {
        LinearLayout r = new LinearLayout(this);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setMinimumHeight(dp(50));
        r.setBackground(Ui.press(new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT)));
        r.addView(Ui.text(this, name, 15, Ui.TEXT, false), new LinearLayout.LayoutParams(0, -2, 1));
        TextView v = Ui.text(this, "", 14, accent, true);
        r.addView(v);
        card.addView(r);
        click(r, action);
        return v;
    }

    private void value(TextView v, String s) { v.setText(s); }

    private static int indexOf(int[] a, int v) {
        for (int i = 0; i < a.length; i++) if (a[i] == v) return i;
        return 0;
    }

    // ---- actions ----
    private Runnable send(final String path, final String params) {
        return new Runnable() { public void run() { svc().command(path, params); } };
    }

    private Runnable pick(final String mime, final int code) {
        return new Runnable() { public void run() {
            svc().touch();
            Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT).setType(mime).addCategory(Intent.CATEGORY_OPENABLE);
            if (code != 4) i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
            else i.putExtra(Intent.EXTRA_MIME_TYPES, // greys out videos and pictures
                    new String[] { "application/x-subrip", "text/*", "application/octet-stream" });
            try { startActivityForResult(i, code); }
            catch (ActivityNotFoundException e) { toast("No file picker on this phone"); }
        } };
    }

    @Override protected void onActivityResult(int code, int result, Intent data) {
        CastService s = svc();
        if (result != RESULT_OK || data == null) return;
        if (s == null) { toast("Please choose the file again"); return; }
        s.touch();
        if (code == 5) {
            boolean sound = Build.VERSION.SDK_INT >= 29 && checkSelfPermission("android.permission.RECORD_AUDIO")
                    == android.content.pm.PackageManager.PERMISSION_GRANTED;
            s.startMirror(result, data, sound);
            return;
        }
        if (code == 4) {
            Uri u = data.getData();
            if (u == null) return;
            String name = s.describe(u, "sub").name.toLowerCase(Locale.US);
            if (!name.endsWith(".srt") && !name.endsWith(".vtt")) toast("Choose a subtitle file (.srt or .vtt)");
            else toast(s.setSubtitle(u) ? "Subtitles added" : "Play a video first");
            return;
        }
        List<Uri> list = new ArrayList<Uri>();
        ClipData clip = data.getClipData();
        if (clip != null) for (int i = 0; i < clip.getItemCount(); i++) list.add(clip.getItemAt(i).getUri());
        else if (data.getData() != null) list.add(data.getData());
        take(list, code == 1 ? "video" : code == 2 ? "photo" : "audio");
    }

    /** A new pick is the playlist: several files as chosen, one file optionally followed by its folder. */
    private void take(List<Uri> list, String type) {
        CastService s = svc();
        if (list.isEmpty()) return;
        List<CastService.Item> picked = new ArrayList<CastService.Item>();
        for (Uri u : list)
            try { picked.add(s.describe(u, type)); }
            catch (RuntimeException e) { toast("One file could not be opened"); }
        if (picked.isEmpty()) return;
        s.queue.clear();
        s.queue.addAll(picked);
        s.index = -1;
        prefs.edit().putBoolean("slidePaused", false).apply();
        show(1);
        if (s.connected) s.play(0);
        else {
            playAfterConnect = 0;
            openSetup();
        }
        if (picked.size() == 1 && prefs.getInt("follow", 0) == 1) {
            if (Library.allowed(this, type)) follow(picked.get(0));
            else {
                followAfterPermission = picked.get(0).uri;
                requestPermissions(new String[] { Library.permission(type) }, 3);
            }
        }
    }

    private void follow(final CastService.Item first) {
        final CastService s = svc();
        final boolean wrap = first.type.equals("photo") || prefs.getInt("repeat", 0) == 2;
        thumbs.execute(new Runnable() { public void run() {
            try {
                List<CastService.Item> more = new ArrayList<CastService.Item>();
                for (Uri u : Library.around(MainActivity.this, first.type, first.name, first.size, wrap))
                    more.add(s.describe(u, first.type));
                if (s.queue.size() == 1 && s.queue.get(0) == first && !more.isEmpty()) {
                    s.queue.addAll(more);
                    s.slideChanged();
                }
            } catch (RuntimeException e) {
                ui.post(new Runnable() { public void run() { toast("Could not read the rest of the folder"); } });
            }
        } });
    }

    private void subtitles() {
        final CastService s = svc();
        boolean has = s.index >= 0 && s.index < s.queue.size() && s.queue.get(s.index).sub != null;
        if (!has) { pick("*/*", 4).run(); return; }
        new AlertDialog.Builder(this).setTitle("Subtitles")
                .setItems(new String[] { "Choose another file", "Turn off" }, new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int i) {
                        if (i == 0) pick("*/*", 4).run();
                        else if (svc() != null) svc().setSubtitle(null);
                    }
                }).show();
    }

    private void chooseTrack() {
        final String[] parts = svc().tracks.split(",");
        if (parts[0].length() == 0 || parts.length < 2) { toast("This file has only one audio track"); return; }
        String[] names = new String[parts.length];
        for (int i = 0; i < parts.length; i++) {
            String[] p = parts[i].split(":");
            names[i] = "Audio " + (i + 1) + (p.length > 1 ? " (" + p[1] + ")" : "");
        }
        new AlertDialog.Builder(this).setTitle("Audio track").setItems(names, new DialogInterface.OnClickListener() {
            public void onClick(DialogInterface d, int i) {
                if (svc() != null) svc().command("/track", "&i=" + parts[i].split(":")[0]);
            }
        }).show();
    }

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_SHORT).show(); }

    private void dialog(String title, String text) {
        new AlertDialog.Builder(this).setTitle(title).setMessage(text).setPositiveButton("OK", null).show();
    }

    private static String clock(int ms) {
        int s = ms / 1000;
        return s >= 3600 ? String.format("%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60)
                : String.format("%d:%02d", s / 60, s % 60);
    }

    /** Shows the file's preview picture, or its icon while there is none. */
    private void picture(final ImageView v, final CastService.Item it, final int size) {
        String icon = it == null ? "cast" : it.type.equals("audio") ? "music" : it.type;
        v.setTag(it == null ? null : it.uri);
        v.setScaleType(ImageView.ScaleType.CENTER);
        v.setImageDrawable(new Ui.Icon(this, icon, Color.WHITE, size > 100 ? 64 : 22));
        if (it == null || it.type.equals("audio")) return;
        if (cache.containsKey(it.uri)) { bitmap(v, cache.get(it.uri)); return; }
        thumbs.execute(new Runnable() { public void run() {
            try {
                final Bitmap b = DocumentsContract.getDocumentThumbnail(getContentResolver(), it.uri,
                        new Point(dp(320), dp(180)), null);
                if (b != null) ui.post(new Runnable() { public void run() {
                    cache.put(it.uri, b);
                    if (it.uri.equals(v.getTag())) bitmap(v, b);
                } });
            } catch (Exception ignored) {
                // some file providers have no previews
            }
        } });
    }

    private void bitmap(ImageView v, Bitmap b) {
        v.setScaleType(ImageView.ScaleType.CENTER_CROP);
        v.setImageBitmap(b);
    }

    private final Runnable refresh = new Runnable() {
        public void run() {
            final CastService s = svc();
            if (s != null) {
                String name = prefs.getString("tvname", "My TV");
                chip.setText(s.connected ? "\u25CF  " + name : "Connect TV");
                chip.setTextColor(s.connected ? Ui.GOOD : Ui.TEXT);
                if (setup.getVisibility() == View.VISIBLE) updateSetup(s);
                if (s.connected && playAfterConnect >= 0 && !changingTv) {
                    s.play(playAfterConnect);
                    playAfterConnect = -1;
                }
                // no dashboard without a TV
                if (!s.connected && setup.getVisibility() != View.VISIBLE) openSetup();
                mirrorText.setText(s.mirroring != null ? "Live on your TV" : "Show your phone screen live");
                boolean isLive = s.mirroring != null;
                if (isLive != (stopLive.getVisibility() == View.VISIBLE)) {
                    stopLive.setVisibility(isLive ? View.VISIBLE : View.GONE);
                    livePanel.setVisibility(isLive ? View.VISIBLE : View.GONE);
                    livePanel.removeAllViews();
                    if (isLive) {
                        fitChoices(livePanel);
                        qualityChoices(livePanel);
                    }
                    if (isLive) {
                        stopLive.setScaleX(.6f);
                        stopLive.setScaleY(.6f);
                        stopLive.setAlpha(0);
                        stopLive.animate().alpha(1).scaleX(1).scaleY(1).setStartDelay(0).setDuration(220);
                    }
                }
                mirrorText.setTextColor(s.mirroring != null ? Ui.GOOD : Ui.MUTED);
                CastService.Item it = s.index >= 0 && s.index < s.queue.size() ? s.queue.get(s.index) : null;
                String key = it == null ? "" : it.token;
                if (!key.equals(shownArt)) {
                    shownArt = key;
                    shape(it == null ? "" : it.type);
                    picture(art, it, 190);
                    miniArt.setBackground(Ui.glow(MainActivity.this, accent, 14));
                    picture(miniArt, it, 40);
                    miniName.setText(it == null ? "" : it.name);
                }
                labelChips();
                boolean running = kind.equals("photo")
                        ? prefs.getInt("slide", 5) > 0 && !prefs.getBoolean("slidePaused", false)
                        : s.state.equals("playing");
                String icon = running ? "pause" : "play";
                if (!icon.equals(shownIcon)) {
                    shownIcon = icon;
                    playPause.setImageDrawable(new Ui.Icon(MainActivity.this, icon, Color.WHITE, 30));
                    miniPlay.setImageDrawable(new Ui.Icon(MainActivity.this, icon, Color.WHITE, 20));
                }
                boolean turn = kind.equals("audio") && s.state.equals("playing");
                if (turn && !spin.isStarted()) spin.start();
                else if (turn && spin.isPaused()) spin.resume();
                else if (!turn && spin.isStarted()) spin.pause();
                now.setText(it == null ? "Nothing playing" : it.name);
                boolean problem = s.connected && !s.message.equals("Connected") && !s.message.startsWith("Found");
                where.setText(it == null && !problem ? "" : problem ? s.message
                        : s.connected ? "Playing on " + name : "TV not connected");
                where.setTextColor(problem ? Ui.BAD : Ui.MUTED);
                if (!dragging) {
                    seek.setMax(Math.max(1, s.dur));
                    seek.setProgress(s.pos);
                    elapsed.setText(clock(s.pos));
                }
                total.setText(clock(s.dur));
                mini.setVisibility(it != null && tab != 1 ? View.VISIBLE : View.GONE);
                miniState.setText(s.dur > 0 ? clock(s.pos) + " of " + clock(s.dur) : "On your TV");
                if (!s.note.equals(shownNote)) {
                    shownNote = s.note;
                    if (shownNote.length() > 0) toast(shownNote);
                }
                if (s.crash.length() > 0 && !tvCrashShown) {
                    tvCrashShown = true;
                    dialog("Sorry about that", "The TV app closed unexpectedly last time. It's ready again.");
                    s.command("/clearcrash", "");
                }
            }
            ui.postDelayed(this, 500);
        }
    };

    private void editQueue(final int n, final Dialog d) {
        new AlertDialog.Builder(this).setItems(new String[] { "Move up", "Move down", "Remove" },
                new DialogInterface.OnClickListener() { public void onClick(DialogInterface x, int what) {
                    CastService s = svc();
                    if (s == null || n >= s.queue.size()) return;
                    CastService.Item playing = s.index >= 0 && s.index < s.queue.size() ? s.queue.get(s.index) : null;
                    int to = what == 0 ? n - 1 : n + 1;
                    if (what == 2) {
                        if (s.queue.remove(n) == playing) { s.command("/stop", ""); playing = null; }
                    } else if (to >= 0 && to < s.queue.size()) Collections.swap(s.queue, n, to);
                    s.index = playing == null ? -1 : s.queue.indexOf(playing);
                    queueBox.removeAllViews();
                    showQueue(s, d);
                } }).show();
    }

    private void showQueue(CastService s, final Dialog d) {
        if (s.queue.isEmpty()) queueBox.addView(Ui.text(this, "Nothing added yet", 13, Ui.MUTED, false));
        for (int i = 0; i < s.queue.size(); i++) {
            final int n = i;
            LinearLayout r = new LinearLayout(this);
            r.setGravity(Gravity.CENTER_VERTICAL);
            r.setPadding(dp(10), dp(8), dp(10), dp(8));
            r.setBackground(Ui.press(Ui.box(this, i == s.index ? Ui.RAISED : Ui.CARD, 16)));
            ImageView thumb = new ImageView(this);
            thumb.setBackground(Ui.glow(this, accent, 10));
            thumb.setClipToOutline(true);
            r.addView(thumb, new LinearLayout.LayoutParams(dp(56), dp(42)));
            picture(thumb, s.queue.get(i), 40);
            TextView t = Ui.text(this, s.queue.get(i).name, 14, i == s.index ? accent : Ui.TEXT, i == s.index);
            t.setSingleLine();
            t.setEllipsize(TextUtils.TruncateAt.MIDDLE);
            t.setPadding(dp(12), 0, 0, 0);
            r.addView(t, new LinearLayout.LayoutParams(0, -2, 1));
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
            p.setMargins(0, 0, 0, dp(8));
            queueBox.addView(r, p);
            click(r, new Runnable() { public void run() { svc().play(n); d.dismiss(); } });
            r.setOnLongClickListener(new View.OnLongClickListener() {
                public boolean onLongClick(View v) { editQueue(n, d); return true; }
            });
        }
    }
}
