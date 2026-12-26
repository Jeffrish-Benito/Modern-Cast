package com.moderncast.remote;

import android.app.*;
import android.content.*;
import android.database.Cursor;
import android.net.Uri;
import android.net.wifi.WifiManager;
import android.os.*;
import android.provider.OpenableColumns;
import com.moderncast.common.*;
import java.io.*;
import java.net.*;
import java.util.*;
import java.util.concurrent.*;

/** Serves the chosen files to the TV and controls it, even with the phone screen off. */
public class CastService extends Service implements Http.Handler {
    public static class Item {
        Uri uri;
        String name, type, mime, token;
        long size;
        Item sub;
    }

    static CastService instance;

    final List<Item> queue = new CopyOnWriteArrayList<Item>();
    private final Map<String, Item> served = new ConcurrentHashMap<String, Item>();
    private final ScheduledExecutorService net = Executors.newSingleThreadScheduledExecutor();
    private final Handler ui = new Handler(Looper.getMainLooper());
    private Http http;
    private PowerManager.WakeLock wake;
    private WifiManager.WifiLock wifi;
    private SharedPreferences prefs;

    volatile String message = "Not connected", state = "idle", tracks = "", crash = "";
    volatile int pos, dur, index = -1;
    volatile boolean connected, searching;
    volatile ScreenCast mirroring;
    private volatile String playId = "";
    private volatile long photoShownAt;
    private int failures, serial;
    private boolean sending;

    @Override public IBinder onBind(Intent i) { return null; }

    @Override public void onCreate() {
        super.onCreate();
        Crash.install(this);
        instance = this;
        prefs = getSharedPreferences("s", MODE_PRIVATE);
        try { http = new Http(0, this); }
        catch (IOException e) { message = "Could not start: " + e.getMessage(); }
        wake = ((PowerManager) getSystemService(POWER_SERVICE))
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "moderncast:serve");
        wifi = ((WifiManager) getApplicationContext().getSystemService(WIFI_SERVICE))
                .createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "moderncast:wifi");
        foreground();
        net.scheduleWithFixedDelay(new Runnable() { public void run() { poll(); } }, 1, 1, TimeUnit.SECONDS);
    }

    @Override public int onStartCommand(Intent i, int f, int id) { return START_NOT_STICKY; }

    @Override public void onDestroy() {
        instance = null;
        net.shutdownNow();
        if (http != null) http.close();
        stopMirror();
        hold(false);
        super.onDestroy();
    }

    private void foreground() {
        Notification.Builder b = new Notification.Builder(this)
                .setSmallIcon(R.drawable.icon).setContentTitle("Modern Cast").setContentText("Ready to cast")
                .setContentIntent(PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class),
                        0x04000000 /* immutable */));
        if (Build.VERSION.SDK_INT >= 26) {
            try {
                // Android 8+ needs a channel; reflection keeps the build tools tiny
                Class<?> c = Class.forName("android.app.NotificationChannel");
                Object ch = c.getConstructor(String.class, CharSequence.class, int.class)
                        .newInstance("cast", "Casting", 2);
                NotificationManager m = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
                NotificationManager.class.getMethod("createNotificationChannel", c).invoke(m, ch);
                Notification.Builder.class.getMethod("setChannelId", String.class).invoke(b, "cast");
            } catch (Exception e) {
                message = "Notification setup failed";
            }
        }
        notification = b.build();
        front(16);
    }

    private Notification notification;

    /** 16 = talking to a device, 32 = sharing the screen (Android 10+). */
    private void front(int type) {
        if (Build.VERSION.SDK_INT >= 29) {
            try {
                Service.class.getMethod("startForeground", int.class, Notification.class, int.class)
                        .invoke(this, 1, notification, type);
                return;
            } catch (Exception e) {
                message = "Could not prepare screen sharing";
            }
        }
        startForeground(1, notification);
    }

    // ---- screen mirroring ----
    void startMirror(int result, Intent data, boolean sound) {
        stopMirror();
        touch();
        try {
            front(16 | 32);
            android.media.projection.MediaProjection p = ((android.media.projection.MediaProjectionManager)
                    getSystemService(MEDIA_PROJECTION_SERVICE)).getMediaProjection(result, data);
            final ScreenCast[] mine = new ScreenCast[1];
            mine[0] = new ScreenCast(this, p, prefs.getString("ip", ""), prefs.getString("pin", ""), sound,
                    new ScreenCast.Done() {
                        public void done(final String error) {
                            ui.post(new Runnable() { public void run() {
                                if (mirroring != mine[0]) return;
                                mirroring = null;
                                hold(false);
                                if (instance != null) front(16);
                                if (error.length() > 0) message = error;
                            } });
                        }
                    });
            mirroring = mine[0];
            mirroring.start();
            hold(true);
        } catch (RuntimeException e) {
            message = "Screen sharing was not allowed";
        }
    }

    void stopMirror() {
        ScreenCast m = mirroring;
        mirroring = null;
        if (m != null) {
            m.end();
            hold(false);
            if (instance != null) front(16);
        }
    }

    private synchronized void hold(boolean on) {
        if (on && !wake.isHeld()) { wake.acquire(); wifi.acquire(); }
        if (!on && wake.isHeld()) { wake.release(); if (wifi.isHeld()) wifi.release(); }
    }

    // ---- file server ----
    Item describe(Uri uri, String type) {
        Item it = new Item();
        it.uri = uri;
        it.type = type;
        it.name = "File";
        it.mime = getContentResolver().getType(uri);
        if (it.mime == null) it.mime = "application/octet-stream";
        Cursor c = getContentResolver().query(uri, null, null, null, null);
        if (c != null) {
            if (c.moveToFirst()) {
                int n = c.getColumnIndex(OpenableColumns.DISPLAY_NAME), s = c.getColumnIndex(OpenableColumns.SIZE);
                if (n >= 0 && c.getString(n) != null) it.name = c.getString(n);
                if (s >= 0) it.size = c.getLong(s);
            }
            c.close();
        }
        byte[] r = new byte[12];
        new java.security.SecureRandom().nextBytes(r);
        StringBuilder t = new StringBuilder();
        for (byte x : r) t.append(String.format("%02x", x & 255));
        it.token = t.toString();
        served.put(it.token, it);
        return it;
    }

    public void handle(Http.Request r, OutputStream out) throws IOException {
        final Item it = r.path.startsWith("/m/") ? served.get(r.path.substring(3)) : null;
        if (it == null) { Http.text(out, "404 Not Found", ""); return; }
        final android.os.ParcelFileDescriptor fd = getContentResolver().openFileDescriptor(it.uri, "r");
        if (fd == null) { Http.text(out, "404 Not Found", ""); return; }
        final long size = fd.getStatSize() >= 0 ? fd.getStatSize() : it.size;
        try {
            Http.file(r, out, new Http.Source() {
                public long length() { return size; }
                public InputStream open(long offset) throws IOException {
                    FileInputStream in = new FileInputStream(fd.getFileDescriptor());
                    in.getChannel().position(offset);
                    return in;
                }
            }, it.mime);
        } finally {
            fd.close();
        }
    }

    // ---- TV control ----
    private static String enc(String s) {
        try { return URLEncoder.encode(s, "UTF-8"); } catch (UnsupportedEncodingException e) { return ""; }
    }

    private boolean call(String path, String params) {
        String ip = prefs.getString("ip", "");
        if (ip.length() == 0) return false;
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL("http://" + ip + ":" + Http.TV_PORT + path + "?pin="
                    + enc(prefs.getString("pin", "")) + params).openConnection();
            c.setConnectTimeout(3000);
            c.setReadTimeout(6000);
            int code = c.getResponseCode();
            if (code == 403) { failures = 3; connected = false; message = "Wrong PIN"; return false; }
            if (code == 429) { failures = 3; connected = false; message = "Too many wrong PINs. Wait a minute."; return false; }
            if (code != 200) return false;
            BufferedReader in = new BufferedReader(new InputStreamReader(c.getInputStream(), "UTF-8"));
            Map<String, String> m = new HashMap<String, String>();
            for (String l; (l = in.readLine()) != null; ) {
                int eq = l.indexOf('=');
                if (eq > 0) m.put(l.substring(0, eq), l.substring(eq + 1));
            }
            in.close();
            read(m);
            failures = 0;
            return true;
        } catch (IOException e) {
            if (++failures >= 3) { connected = false; message = "TV not reachable. Is Modern Cast open on the TV?"; }
            return false;
        } finally {
            if (c != null) c.disconnect();
        }
    }

    private void read(Map<String, String> m) throws UnsupportedEncodingException {
        connected = true;
        state = m.containsKey("state") ? m.get("state") : "idle";
        tracks = m.containsKey("tracks") ? m.get("tracks") : "";
        crash = URLDecoder.decode(m.containsKey("crash") ? m.get("crash") : "", "UTF-8");
        try {
            pos = Integer.parseInt(m.get("pos"));
            dur = Integer.parseInt(m.get("dur"));
        } catch (NumberFormatException ignored) { }
        String error = URLDecoder.decode(m.containsKey("error") ? m.get("error") : "", "UTF-8");
        message = error.length() > 0 ? error : "Connected";
        // "ended" counts only for the item we sent last
        if (playId.equals(m.get("id")) && state.equals("ended")) {
            playId = "";
            advance();
        }
    }

    private void poll() {
        try {
            long now = System.currentTimeMillis();
            boolean busy = false;
            if (prefs.getString("ip", "").length() > 0 && (connected || failures < 3)) {
                if (call("/status", "")) {
                    busy = state.equals("playing") || state.equals("loading") || state.equals("paused");
                    int sec = prefs.getInt("slide", 5);
                    if (state.equals("photo") && sec > 0 && index >= 0 && index + 1 < queue.size()
                            && queue.get(index + 1).type.equals("photo")) {
                        busy = true;
                        if (photoShownAt == 0) photoShownAt = now;
                        else if (now - photoShownAt >= sec * 1000L) playNow(index + 1, 0);
                    }
                }
            }
            hold(busy || mirroring != null);
        } catch (Exception e) {
            message = "Error: " + e.getMessage();
        }
    }

    private void advance() {
        int repeat = prefs.getInt("repeat", 0); // 0 next, 1 one, 2 all, 3 stop
        if (repeat == 1) playNow(index, 0);
        else if (repeat != 3 && index + 1 < queue.size()) playNow(index + 1, 0);
        else if (repeat == 2 && !queue.isEmpty()) playNow(0, 0);
    }

    private void playNow(int i, int at) {
        if (i < 0 || i >= queue.size() || http == null) return;
        stopMirror();
        Item it = queue.get(i);
        index = i;
        photoShownAt = 0;
        playId = String.valueOf(++serial) + "-" + System.currentTimeMillis();
        sendSettings();
        String sub = it.sub != null ? "&sub=" + enc("/m/" + it.sub.token) : "";
        if (!call("/play", "&port=" + http.port() + "&path=" + enc("/m/" + it.token) + "&type=" + it.type
                + "&name=" + enc(it.name) + "&id=" + playId + "&at=" + at + "&rot=" + rotationOf(it) + sub))
            if (message.equals("Connected")) message = "TV did not answer";
    }

    private int rotationOf(Item it) {
        if (!it.type.equals("photo") || Build.VERSION.SDK_INT < 24) return 0;
        try {
            InputStream in = getContentResolver().openInputStream(it.uri);
            Class<?> c = android.media.ExifInterface.class;
            Object exif = c.getConstructor(InputStream.class).newInstance(in);
            int o = (Integer) c.getMethod("getAttributeInt", String.class, int.class).invoke(exif, "Orientation", 1);
            in.close();
            return o == 6 ? 90 : o == 3 ? 180 : o == 8 ? 270 : 0;
        } catch (Exception e) {
            return 0;
        }
    }

    private void sendSettings() {
        call("/set", "&scale=" + prefs.getString("scale", "fit") + "&speed=" + prefs.getInt("speed", 100)
                + "&subsize=" + prefs.getInt("subsize", 30) + "&subdelay=" + prefs.getInt("subdelay", 0)
                + "&subyellow=" + prefs.getInt("subyellow", 0) + "&title=" + prefs.getInt("title", 1)
                + "&accent=" + enc(prefs.getString("accent2", "#8B7CFF")));
    }

    // ---- used by the screen ----
    Item subtitle;

    void touch() { failures = 0; }

    void connect() { touch(); connected = false; message = "Connecting..."; net.execute(new Runnable() { public void run() {
        sendSettings();
    } }); }

    void settingsChanged() { touch(); net.execute(new Runnable() { public void run() { sendSettings(); } }); }

    void play(final int i) { touch(); hold(true); net.execute(new Runnable() { public void run() { playNow(i, 0); } }); }

    void command(final String path, final String params) {
        touch();
        net.execute(new Runnable() { public void run() { call(path, params); } });
    }

    void setSubtitle(Uri u) {
        Item s = describe(u, "sub");
        if (index >= 0 && index < queue.size() && queue.get(index).type.equals("video")) {
            queue.get(index).sub = s;
            if (http != null) command("/sub", "&port=" + http.port() + "&sub=" + enc("/m/" + s.token));
        } else subtitle = s; // goes with the next video picked
    }

    /** TVs heard recently: address to name, and when each last answered. */
    final Map<String, String> tvs = new ConcurrentHashMap<String, String>();
    private final Map<String, Long> heard = new ConcurrentHashMap<String, Long>();

    /** One quiet look for TVs on Wi-Fi or this phone's hotspot. Runs apart from the TV commands. */
    synchronized void find() {
        if (searching) return;
        touch();
        searching = true;
        new Thread() { public void run() {
            DatagramSocket s = null;
            try {
                s = new DatagramSocket();
                s.setBroadcast(true);
                s.setSoTimeout(500);
                byte[] q = "TVCAST?".getBytes("UTF-8");
                List<InetAddress> targets = new ArrayList<InetAddress>();
                targets.add(InetAddress.getByName("255.255.255.255"));
                for (NetworkInterface n : Collections.list(NetworkInterface.getNetworkInterfaces()))
                    for (InterfaceAddress a : n.getInterfaceAddresses())
                        if (a.getBroadcast() != null) targets.add(a.getBroadcast());
                for (InetAddress a : targets)
                    try { s.send(new DatagramPacket(q, q.length, a, Http.FIND_PORT)); } catch (IOException ignored) { }
                long end = System.currentTimeMillis() + 2000;
                byte[] buf = new byte[128];
                while (System.currentTimeMillis() < end) {
                    DatagramPacket p = new DatagramPacket(buf, buf.length);
                    try { s.receive(p); }
                    catch (SocketTimeoutException e) { continue; }
                    String reply = new String(buf, 0, p.getLength(), "UTF-8");
                    if (!reply.startsWith("TVCAST ")) continue;
                    String ip = p.getAddress().getHostAddress();
                    tvs.put(ip, reply.substring(7));
                    heard.put(ip, System.currentTimeMillis());
                }
            } catch (IOException ignored) {
                // no network yet: the screen keeps searching
            } finally {
                if (s != null) s.close();
                for (Map.Entry<String, Long> e : heard.entrySet())
                    if (System.currentTimeMillis() - e.getValue() > 9000) {
                        tvs.remove(e.getKey());
                        heard.remove(e.getKey());
                    }
                searching = false;
            }
        } }.start();
    }
}
