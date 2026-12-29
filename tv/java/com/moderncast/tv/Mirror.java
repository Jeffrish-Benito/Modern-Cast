package com.moderncast.tv;

import android.media.*;
import android.view.Surface;
import com.moderncast.common.Http;
import java.io.*;
import java.net.*;
import java.nio.ByteBuffer;
import java.util.concurrent.*;

/** Receives and shows the phone's screen. */
class Mirror {
    interface Screen {
        boolean allow(String pin);
        /** Gets the TV screen ready; returns where to draw, or null. */
        Surface open();
        void size(int w, int h);
        void closed(String error);
        /** The audio session the TV's sound settings are attached to. */
        int session();
    }

    private final ServerSocket server;
    private final Screen screen;
    private volatile Socket current;

    Mirror(Screen s) throws IOException {
        screen = s;
        server = new ServerSocket();
        server.setReuseAddress(true);
        server.bind(new InetSocketAddress(Http.TV_PORT + 2));
        new Thread() {
            public void run() {
                while (!server.isClosed()) {
                    try { receive(server.accept()); }
                    catch (IOException ignored) { }
                }
            }
        }.start();
    }

    void stop() {
        try { if (current != null) current.close(); } catch (IOException ignored) { }
    }

    void close() {
        stop();
        try { server.close(); } catch (IOException ignored) { }
    }

    private void receive(Socket s) {
        current = s;
        MediaCodec codec = null;
        AudioTrack track = null;
        Thread player = null;
        final ArrayBlockingQueue<byte[]> sound = new ArrayBlockingQueue<byte[]>(12);
        boolean opened = false;
        String error = "";
        try {
            s.setSoTimeout(5000);
            DataInputStream in = new DataInputStream(new BufferedInputStream(s.getInputStream(), 64 * 1024));
            if (!screen.allow(in.readUTF())) return;
            s.getOutputStream().write(1);
            s.setSoTimeout(15000);
            Surface surface = screen.open();
            if (surface == null) return;
            opened = true;
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            while (true) {
                int type = in.readByte(), len = in.readInt();
                if (len < 0 || len > 4 * 1024 * 1024) throw new IOException("bad data");
                byte[] data = new byte[len];
                in.readFully(data);
                if (type == 1) {
                    DataInputStream d = new DataInputStream(new ByteArrayInputStream(data));
                    int w = d.readInt(), h = d.readInt();
                    MediaFormat f = MediaFormat.createVideoFormat("video/avc", w, h);
                    for (String key : new String[] { "csd-0", "csd-1" }) {
                        int n = d.readInt();
                        if (n < 0 || n > 4096) throw new IOException("bad data");
                        byte[] c = new byte[n];
                        d.readFully(c);
                        if (n > 0) f.setByteBuffer(key, ByteBuffer.wrap(c));
                    }
                    if (codec != null) codec.release();
                    screen.size(w, h);
                    codec = MediaCodec.createDecoderByType("video/avc");
                    codec.configure(f, surface, null, 0);
                    codec.start();
                } else if (type == 2 && codec != null) {
                    int i = -1;
                    for (int tries = 0; i < 0 && tries < 100; tries++) {
                        draw(codec, info);
                        i = codec.dequeueInputBuffer(10000);
                    }
                    if (i < 0) throw new IOException("the TV decoder stalled");
                    ByteBuffer b = codec.getInputBuffer(i);
                    b.clear();
                    b.put(data);
                    codec.queueInputBuffer(i, 0, len, System.nanoTime() / 1000, 0);
                    draw(codec, info);
                } else if (type == 3) {
                    if (track == null) {
                        int min = AudioTrack.getMinBufferSize(44100, AudioFormat.CHANNEL_OUT_STEREO,
                                AudioFormat.ENCODING_PCM_16BIT);
                        track = new AudioTrack(AudioManager.STREAM_MUSIC, 44100, AudioFormat.CHANNEL_OUT_STEREO,
                                AudioFormat.ENCODING_PCM_16BIT, Math.max(min, 16 * 1024), AudioTrack.MODE_STREAM, screen.session());
                        track.play();
                        final AudioTrack t = track;
                        player = new Thread() {
                            public void run() {
                                try {
                                    while (!isInterrupted()) {
                                        byte[] a = sound.take();
                                        t.write(a, 0, a.length);
                                    }
                                } catch (InterruptedException ignored) { }
                            }
                        };
                        player.start();
                    }
                    if (!sound.offer(data)) sound.clear(); // drop old sound rather than fall behind
                }
            }
        } catch (EOFException ignored) {
            // the phone stopped
        } catch (IOException e) {
            if (!s.isClosed()) error = "Screen mirroring was interrupted";
        } catch (RuntimeException e) {
            error = "This TV could not show the screen";
        } finally {
            if (player != null) {
                player.interrupt();
                try { player.join(1000); } catch (InterruptedException ignored) { }
            }
            if (track != null) track.release();
            if (codec != null) codec.release();
            try { s.close(); } catch (IOException ignored) { }
            current = null;
            if (opened) screen.closed(error);
        }
    }

    private static void draw(MediaCodec c, MediaCodec.BufferInfo info) {
        for (int o; (o = c.dequeueOutputBuffer(info, 0)) != MediaCodec.INFO_TRY_AGAIN_LATER; )
            if (o >= 0) c.releaseOutputBuffer(o, true);
    }
}
