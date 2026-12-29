package com.moderncast.remote;

import android.graphics.Point;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.media.*;
import android.media.projection.MediaProjection;
import android.os.Build;
import android.view.Surface;
import android.view.WindowManager;
import com.moderncast.common.Http;
import java.io.*;
import java.net.*;
import java.nio.ByteBuffer;

/**
 * Sends the phone's screen (and, on Android 10+, its sound) to the TV.
 * Packets: type (1 = new picture size + codec setup, 2 = video, 3 = sound), length, data.
 */
class ScreenCast extends Thread {
    interface Done { void done(String error); }

    private final CastService service;
    private final MediaProjection projection;
    private final String ip, pin;
    private final boolean sound;
    private final Done done;
    private volatile boolean running = true;
    private DataOutputStream out;
    private Socket socket;

    ScreenCast(CastService service, MediaProjection projection, String ip, String pin, boolean sound, Done done) {
        this.service = service;
        this.projection = projection;
        this.ip = ip;
        this.pin = pin;
        this.sound = sound;
        this.done = done;
    }

    void end() {
        running = false;
        try { if (socket != null) socket.close(); } catch (IOException ignored) { }
    }

    private synchronized void send(int type, byte[] data, int len) throws IOException {
        out.writeByte(type);
        out.writeInt(len);
        out.write(data, 0, len);
        out.flush();
    }

    /** 960, 1280 or 1600 long by quality, never over 1072 tall (small TV decoders cut more), in multiples of 16. */
    private int quality() { return service.getSharedPreferences("s", 0).getInt("quality", 1); }

    private Point size() {
        Point p = new Point();
        ((WindowManager) service.getSystemService(android.content.Context.WINDOW_SERVICE))
                .getDefaultDisplay().getRealSize(p);
        float f = Math.min(Math.min(1f, new int[] { 960, 1280, 1600 }[quality()] / (float) Math.max(p.x, p.y)), 1072f / p.y);
        return new Point((int) (p.x * f) / 16 * 16, (int) (p.y * f) / 16 * 16);
    }

    @Override public void run() {
        String error = "";
        MediaCodec codec = null;
        Surface surface = null;
        VirtualDisplay display = null;
        Thread audio = null;
        try {
            socket = new Socket();
            socket.setTcpNoDelay(true);
            socket.connect(new InetSocketAddress(ip, Http.TV_PORT + 2), 4000);
            out = new DataOutputStream(new BufferedOutputStream(socket.getOutputStream(), 64 * 1024));
            out.writeUTF(pin);
            out.flush();
            socket.setSoTimeout(5000);
            if (socket.getInputStream().read() != 1) throw new IOException("The TV refused the PIN");
            if (sound) {
                audio = new Thread() { public void run() { sound(); } };
                audio.start();
            }
            Point size = null;
            byte[] buf = new byte[256 * 1024];
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            long checked = 0;
            int shownQuality = -1;
            while (running) {
                long now = System.currentTimeMillis();
                if (now - checked > 500) { // the phone may have been turned
                    checked = now;
                    Point s = size();
                    int q = quality();
                    if (size == null || !s.equals(size) || q != shownQuality) {
                        shownQuality = q;
                        size = s;
                        if (display != null) display.setSurface(null);
                        if (codec != null) { codec.stop(); codec.release(); surface.release(); }
                        MediaFormat f = MediaFormat.createVideoFormat("video/avc", s.x, s.y);
                        f.setInteger(MediaFormat.KEY_COLOR_FORMAT,
                                MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface);
                        f.setInteger(MediaFormat.KEY_BIT_RATE, new int[] { 2500000, 4500000, 8000000 }[q]);
                        f.setInteger("priority", 0); // real time
                        f.setInteger(MediaFormat.KEY_FRAME_RATE, 30);
                        f.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1);
                        f.setLong("repeat-previous-frame-after", 100000);
                        codec = MediaCodec.createEncoderByType("video/avc");
                        codec.configure(f, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
                        surface = codec.createInputSurface();
                        codec.start();
                        if (display == null) display = projection.createVirtualDisplay("ModernCast", s.x, s.y, 320,
                                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, surface, null, null);
                        else {
                            display.resize(s.x, s.y, 320);
                            display.setSurface(surface);
                        }
                    }
                }
                int i = codec.dequeueOutputBuffer(info, 20000);
                if (i == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    MediaFormat f = codec.getOutputFormat();
                    ByteArrayOutputStream b = new ByteArrayOutputStream();
                    DataOutputStream d = new DataOutputStream(b);
                    d.writeInt(size.x);
                    d.writeInt(size.y);
                    for (String key : new String[] { "csd-0", "csd-1" }) {
                        ByteBuffer c = f.getByteBuffer(key);
                        byte[] a = new byte[c == null ? 0 : c.remaining()];
                        if (c != null) c.duplicate().get(a);
                        d.writeInt(a.length);
                        d.write(a);
                    }
                    send(1, b.toByteArray(), b.size());
                } else if (i >= 0) {
                    if (info.size > 0 && (info.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0) {
                        if (buf.length < info.size) buf = new byte[info.size * 2];
                        ByteBuffer o = codec.getOutputBuffer(i);
                        o.position(info.offset);
                        o.get(buf, 0, info.size);
                        send(2, buf, info.size);
                    }
                    codec.releaseOutputBuffer(i, false);
                }
            }
        } catch (Exception e) {
            if (running) error = "Screen mirroring stopped: " + e.getMessage();
        } finally {
            end();
            if (audio != null) try { audio.join(1000); } catch (InterruptedException ignored) { }
            if (display != null) display.release();
            if (codec != null) codec.release();
            if (surface != null) surface.release();
            projection.stop();
            done.done(error);
        }
    }

    /** Android 10+ lets apps that allow it be recorded; reflection keeps the build tools small. */
    private void sound() {
        AudioRecord rec = null;
        try {
            Class<?> config = Class.forName("android.media.AudioPlaybackCaptureConfiguration");
            Class<?> builder = Class.forName("android.media.AudioPlaybackCaptureConfiguration$Builder");
            Object b = builder.getConstructor(MediaProjection.class).newInstance(projection);
            for (int usage : new int[] { AudioAttributes.USAGE_MEDIA, AudioAttributes.USAGE_GAME,
                    AudioAttributes.USAGE_UNKNOWN })
                builder.getMethod("addMatchingUsage", int.class).invoke(b, usage);
            AudioRecord.Builder r = new AudioRecord.Builder()
                    .setAudioFormat(new AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(44100).setChannelMask(AudioFormat.CHANNEL_IN_STEREO).build())
                    .setBufferSizeInBytes(32 * 1024);
            AudioRecord.Builder.class.getMethod("setAudioPlaybackCaptureConfig", config)
                    .invoke(r, builder.getMethod("build").invoke(b));
            rec = r.build();
            rec.startRecording();
            byte[] buf = new byte[4096];
            while (running) {
                int n = rec.read(buf, 0, buf.length);
                if (n <= 0) break;
                send(3, buf, n);
            }
        } catch (Exception ignored) {
            // the picture still works without sound
        } finally {
            if (rec != null) rec.release();
        }
    }
}
