package com.moderncast.remote;

import android.content.ContentUris;
import android.content.Context;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.provider.MediaStore;
import java.util.*;

/** Finds the files that sit next to a picked one, to play the rest of its folder. */
class Library {
    static String permission(String type) {
        if (Build.VERSION.SDK_INT < 33) return "android.permission.READ_EXTERNAL_STORAGE";
        return "android.permission.READ_MEDIA_" + (type.equals("video") ? "VIDEO" : type.equals("photo") ? "IMAGES" : "AUDIO");
    }

    static boolean allowed(Context c, String type) {
        return c.checkSelfPermission(permission(type)) == PackageManager.PERMISSION_GRANTED;
    }

    private static class File {
        long id;
        String name;
    }

    /**
     * Other files of the same folder, in name order, starting after the picked one.
     * With wrap, the files before it follow at the end.
     */
    static List<Uri> around(Context c, String type, String name, long size, boolean wrap) {
        List<Uri> out = new ArrayList<Uri>();
        Uri table = type.equals("video") ? MediaStore.Video.Media.EXTERNAL_CONTENT_URI
                : type.equals("photo") ? MediaStore.Images.Media.EXTERNAL_CONTENT_URI
                : MediaStore.Audio.Media.EXTERNAL_CONTENT_URI;
        String path = null;
        Cursor q = c.getContentResolver().query(table, new String[] { "_data" }, "_display_name=? AND _size=?",
                new String[] { name, String.valueOf(size) }, null);
        if (q != null) {
            if (q.moveToFirst()) path = q.getString(0);
            q.close();
        }
        if (path == null || path.lastIndexOf('/') < 0) return out;
        String dir = path.substring(0, path.lastIndexOf('/') + 1);
        q = c.getContentResolver().query(table, new String[] { "_id", "_data", "_display_name" }, "_data LIKE ?",
                new String[] { dir + "%" }, null);
        if (q == null) return out;
        List<File> files = new ArrayList<File>();
        while (q.moveToNext()) {
            String d = q.getString(1);
            if (d == null || !d.startsWith(dir) || d.indexOf('/', dir.length()) >= 0 || q.getString(2) == null) continue;
            File f = new File();
            f.id = q.getLong(0);
            f.name = q.getString(2);
            files.add(f);
        }
        q.close();
        Collections.sort(files, new Comparator<File>() {
            public int compare(File a, File b) { return natural(a.name, b.name); }
        });
        int at = -1;
        for (int i = 0; i < files.size(); i++) if (files.get(i).name.equals(name)) at = i;
        if (at < 0) return out;
        int n = wrap ? files.size() - 1 : files.size() - 1 - at;
        for (int k = 1; k <= Math.min(n, 500); k++)
            out.add(ContentUris.withAppendedId(table, files.get((at + k) % files.size()).id));
        return out;
    }

    /** "Episode 2" comes before "Episode 10". */
    static int natural(String a, String b) {
        int i = 0, j = 0;
        while (i < a.length() && j < b.length()) {
            char x = a.charAt(i), y = b.charAt(j);
            if (Character.isDigit(x) && Character.isDigit(y)) {
                int s = i, t = j;
                while (i < a.length() && Character.isDigit(a.charAt(i))) i++;
                while (j < b.length() && Character.isDigit(b.charAt(j))) j++;
                int r = new java.math.BigInteger(a.substring(s, i)).compareTo(new java.math.BigInteger(b.substring(t, j)));
                if (r != 0) return r;
            } else {
                int r = Character.toLowerCase(x) - Character.toLowerCase(y);
                if (r != 0) return r;
                i++;
                j++;
            }
        }
        return (a.length() - i) - (b.length() - j);
    }
}
