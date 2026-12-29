package com.moderncast.tv;

import com.moderncast.common.Http;
import java.io.*;
import java.net.*;
import java.util.concurrent.*;

/**
 * Sits between the player and the phone and keeps up to 12 MB in hand,
 * so a short Wi-Fi dip does not stop the picture.
 */
class ReadAhead implements Http.Handler {
    private static final int CHUNK = 64 * 1024, LARGE = 192, SMALL = 32; // 12 MB, 2 MB
    private final java.util.concurrent.atomic.AtomicInteger active = new java.util.concurrent.atomic.AtomicInteger();
    private final Http http;
    private volatile String source = "", token = "";

    ReadAhead() throws IOException { http = new Http(0, this); }

    String wrap(String url) {
        source = url;
        token = Long.toHexString(new java.security.SecureRandom().nextLong());
        return "http://127.0.0.1:" + http.port() + "/" + token;
    }

    void close() { http.close(); }

    public void handle(Http.Request r, OutputStream out) throws IOException {
        if (!r.ip.equals("127.0.0.1") || !r.path.equals("/" + token)) { Http.text(out, "404 Not Found", ""); return; }
        final HttpURLConnection c = (HttpURLConnection) new URL(source).openConnection();
        c.setConnectTimeout(5000);
        c.setReadTimeout(30000);
        c.setRequestMethod("HEAD".equals(r.method) ? "HEAD" : "GET");
        if (r.range != null) c.setRequestProperty("Range", r.range);
        Thread filler = null;
        final boolean[] stop = new boolean[1];
        try {
            int code = c.getResponseCode();
            StringBuilder head = new StringBuilder("HTTP/1.1 ").append(code).append(' ')
                    .append(c.getResponseMessage()).append("\r\nConnection: close\r\n");
            for (String name : new String[] { "Content-Type", "Content-Length", "Content-Range", "Accept-Ranges" }) {
                String v = c.getHeaderField(name);
                if (v != null) head.append(name).append(": ").append(v).append("\r\n");
            }
            out.write(head.append("\r\n").toString().getBytes("US-ASCII"));
            if (code >= 400 || "HEAD".equals(r.method)) return;
            final ArrayBlockingQueue<byte[]> ready = new ArrayBlockingQueue<byte[]>(active.getAndIncrement() == 0 ? LARGE : SMALL);
            final InputStream in = c.getInputStream();
            filler = new Thread() {
                public void run() {
                    try {
                        byte[] buf = new byte[CHUNK];
                        boolean more = true;
                        while (more && !stop[0]) {
                            int n = 0;
                            while (n < CHUNK) {
                                int k = in.read(buf, n, CHUNK - n);
                                if (k < 0) { more = false; break; }
                                n += k;
                            }
                            if (n > 0) ready.put(java.util.Arrays.copyOf(buf, n));
                        }
                    } catch (IOException ignored) {
                        // the player asks again from where it got to
                    } catch (InterruptedException e) {
                        return;
                    }
                    try { ready.put(new byte[0]); } catch (InterruptedException ignored) { }
                }
            };
            filler.start();
            try {
                for (byte[] a; (a = ready.take()).length > 0; ) out.write(a);
            } catch (InterruptedException ignored) { }
        } finally {
            stop[0] = true;
            if (filler != null) { filler.interrupt(); active.decrementAndGet(); }
            c.disconnect();
        }
    }
}
