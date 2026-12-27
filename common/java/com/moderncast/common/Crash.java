package com.moderncast.common;

import android.content.Context;
import android.os.Process;
import java.io.*;

/** Saves the reason for a crash so it can be shown on the next start. */
public class Crash {
    private static boolean installed;

    public static synchronized void install(Context c) {
        if (installed) return;
        installed = true;
        final File f = new File(c.getFilesDir(), "crash.txt");
        final Thread.UncaughtExceptionHandler old = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler(new Thread.UncaughtExceptionHandler() {
            public void uncaughtException(Thread t, Throwable e) {
                try {
                    StringWriter w = new StringWriter();
                    e.printStackTrace(new PrintWriter(w));
                    String s = new java.util.Date() + "\n" + w;
                    FileOutputStream o = new FileOutputStream(f);
                    o.write(s.substring(0, Math.min(s.length(), 1500)).getBytes("UTF-8"));
                    o.close();
                } catch (Throwable ignored) { }
                if (old != null) old.uncaughtException(t, e);
                else Process.killProcess(Process.myPid());
            }
        });
    }

    public static String read(Context c) {
        try {
            FileInputStream in = c.openFileInput("crash.txt");
            byte[] b = new byte[6000];
            int n = in.read(b);
            in.close();
            return n > 0 ? new String(b, 0, n, "UTF-8") : "";
        } catch (IOException e) {
            return "";
        }
    }

    public static void clear(Context c) { c.deleteFile("crash.txt"); }
}
