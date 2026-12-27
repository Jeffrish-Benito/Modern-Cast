package com.moderncast.tv;

import java.util.*;
import java.util.regex.*;

/** Minimal SRT and WebVTT reader. */
class Subtitles {
    private static final Pattern TIME = Pattern.compile(
            "(?:(\\d+):)?(\\d\\d):(\\d\\d)[,.](\\d{1,3})\\s*-->\\s*(?:(\\d+):)?(\\d\\d):(\\d\\d)[,.](\\d{1,3})");
    private final ArrayList<long[]> times = new ArrayList<long[]>();
    private final ArrayList<String> texts = new ArrayList<String>();

    Subtitles(String srt) {
        String[] lines = srt.replace("\r", "").split("\n");
        for (int i = 0; i < lines.length; i++) {
            Matcher m = TIME.matcher(lines[i]);
            if (!m.find()) continue;
            StringBuilder t = new StringBuilder();
            while (i + 1 < lines.length && lines[i + 1].trim().length() > 0) {
                if (t.length() > 0) t.append('\n');
                t.append(lines[++i].replaceAll("<[^>]*>|\\{[^}]*\\}", ""));
            }
            times.add(new long[] { ms(m, 1), ms(m, 5) });
            texts.add(t.toString());
        }
    }

    private static long ms(Matcher m, int g) {
        return (m.group(g) == null ? 0 : Long.parseLong(m.group(g))) * 3600000 + Long.parseLong(m.group(g + 1)) * 60000
                + Long.parseLong(m.group(g + 2)) * 1000 + Long.parseLong((m.group(g + 3) + "00").substring(0, 3));
    }

    String at(long pos) {
        for (int i = 0; i < times.size(); i++)
            if (pos >= times.get(i)[0] && pos <= times.get(i)[1]) return texts.get(i);
        return "";
    }
}
