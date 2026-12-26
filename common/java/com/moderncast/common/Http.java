package com.moderncast.common;

import java.io.*;
import java.net.*;
import java.util.*;
import java.util.concurrent.*;

/** Tiny HTTP server (GET/HEAD only), no libraries. */
public class Http {
    public static final int TV_PORT = 47810, FIND_PORT = 47811;

    public static class Request {
        public String method, path, ip, range;
        public final Map<String, String> q = new HashMap<String, String>();
        public String get(String k, String def) { String v = q.get(k); return v == null ? def : v; }
        public int num(String k, int def) {
            try { return Integer.parseInt(get(k, "")); } catch (NumberFormatException e) { return def; }
        }
    }

    public interface Handler { void handle(Request r, OutputStream out) throws IOException; }

    /** A file that can be opened at any offset. */
    public interface Source {
        long length();
        InputStream open(long offset) throws IOException;
    }

    private final ServerSocket server;
    private final ExecutorService pool = Executors.newCachedThreadPool();
    private final Set<Socket> open = Collections.synchronizedSet(new HashSet<Socket>());

    public Http(int port, final Handler h) throws IOException {
        server = new ServerSocket();
        server.setReuseAddress(true);
        server.bind(new InetSocketAddress(port));
        pool.execute(new Runnable() {
            public void run() {
                while (!server.isClosed()) {
                    try {
                        final Socket s = server.accept();
                        open.add(s);
                        pool.execute(new Runnable() { public void run() { serve(s, h); } });
                    } catch (IOException e) {
                        if (server.isClosed()) return;
                    } catch (RejectedExecutionException e) {
                        return;
                    }
                }
            }
        });
    }

    public int port() { return server.getLocalPort(); }

    public void close() {
        try { server.close(); } catch (IOException ignored) { }
        synchronized (open) {
            for (Socket s : open) try { s.close(); } catch (IOException ignored) { }
        }
        pool.shutdown();
    }

    private void serve(Socket s, Handler h) {
        try {
            s.setSoTimeout(15000);
            InputStream in = new BufferedInputStream(s.getInputStream());
            String first = line(in);
            if (first == null) return;
            String[] p = first.split(" ");
            if (p.length < 2) return;
            Request r = new Request();
            r.method = p[0];
            r.ip = s.getInetAddress().getHostAddress();
            int qm = p[1].indexOf('?');
            r.path = qm < 0 ? p[1] : p[1].substring(0, qm);
            if (qm >= 0) for (String kv : p[1].substring(qm + 1).split("&")) {
                int eq = kv.indexOf('=');
                if (eq > 0) r.q.put(kv.substring(0, eq), URLDecoder.decode(kv.substring(eq + 1), "UTF-8"));
            }
            String l;
            int count = 0;
            while ((l = line(in)) != null && l.length() > 0) {
                if (++count > 100) return;
                if (l.regionMatches(true, 0, "Range:", 0, 6)) r.range = l.substring(6).trim();
            }
            OutputStream out = s.getOutputStream();
            h.handle(r, out);
            out.flush();
        } catch (IOException ignored) {
            // the player closes connections when it seeks
        } catch (RuntimeException ignored) {
            // malformed request, or a file that is no longer readable
        } finally {
            open.remove(s);
            try { s.close(); } catch (IOException ignored) { }
        }
    }

    private static String line(InputStream in) throws IOException {
        StringBuilder b = new StringBuilder();
        int c;
        while ((c = in.read()) != -1) {
            if (c == '\n') return b.toString();
            if (c != '\r') b.append((char) c);
            if (b.length() > 8192) return null;
        }
        return b.length() == 0 ? null : b.toString();
    }

    private static void head(OutputStream out, String status, String type, long len, String extra) throws IOException {
        out.write(("HTTP/1.1 " + status + "\r\nContent-Type: " + type + "\r\nContent-Length: " + len
                + "\r\nConnection: close\r\n" + extra + "\r\n").getBytes("US-ASCII"));
    }

    public static void text(OutputStream out, String status, String body) throws IOException {
        byte[] b = body.getBytes("UTF-8");
        head(out, status, "text/plain; charset=utf-8", b.length, "");
        out.write(b);
    }

    public static void file(Request r, OutputStream out, Source src, String type) throws IOException {
        long len = src.length(), start = 0, end = len - 1;
        boolean partial = false;
        if (r.range != null && r.range.startsWith("bytes=")) {
            String[] a = r.range.substring(6).split("-", -1);
            try {
                if (a[0].length() == 0) start = Math.max(0, len - Long.parseLong(a[1]));
                else {
                    start = Long.parseLong(a[0]);
                    if (a.length > 1 && a[1].length() > 0) end = Math.min(end, Long.parseLong(a[1]));
                }
                partial = true;
            } catch (RuntimeException e) {
                start = 0;
                end = len - 1;
            }
        }
        if (partial && (start > end || start < 0)) {
            head(out, "416 Range Not Satisfiable", type, 0, "Content-Range: bytes */" + len + "\r\n");
            return;
        }
        long left = end - start + 1;
        head(out, partial ? "206 Partial Content" : "200 OK", type, left, "Accept-Ranges: bytes\r\n"
                + (partial ? "Content-Range: bytes " + start + "-" + end + "/" + len + "\r\n" : ""));
        if ("HEAD".equals(r.method)) return;
        InputStream in = src.open(start);
        try {
            byte[] buf = new byte[64 * 1024];
            while (left > 0) {
                int n = in.read(buf, 0, (int) Math.min(buf.length, left));
                if (n < 0) break;
                out.write(buf, 0, n);
                left -= n;
            }
        } finally {
            in.close();
        }
    }
}
