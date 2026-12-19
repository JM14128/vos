package com.vos.iosbar;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class PortLrc {
    private static final Pattern TAG = Pattern.compile("\\[(\\d{1,3}):(\\d{1,2})(?:[.:](\\d{1,3}))?]");

    public static final class Line {
        public final long time;
        public final String text;
        public final String trans;

        Line(long time, String text, String trans) {
            this.time = time;
            this.text = text;
            this.trans = trans;
        }
    }

    public final String rawLrc;
    public final String rawTrans;
    public final Line[] lines;

    private PortLrc(String rawLrc, String rawTrans, Line[] lines) {
        this.rawLrc = rawLrc;
        this.rawTrans = rawTrans;
        this.lines = lines;
    }

    public static PortLrc parse(String lrc, String trans) {
        if (lrc == null || lrc.isEmpty()) {
            return null;
        }
        Map<Long, String> main = parseMap(lrc);
        Map<Long, String> tr = trans == null ? new TreeMap<>() : parseMap(trans);
        if (main.isEmpty()) {
            return null;
        }
        List<Line> out = new ArrayList<>();
        for (Map.Entry<Long, String> e : main.entrySet()) {
            out.add(new Line(e.getKey(), e.getValue(), tr.get(e.getKey())));
        }
        return new PortLrc(lrc, trans, out.toArray(new Line[0]));
    }

    public static PortLrc fromLines(long[] times, String[] texts, String[] trans) {
        if (times == null || texts == null || times.length == 0) {
            return null;
        }
        int n = Math.min(times.length, texts.length);
        Line[] lines = new Line[n];
        for (int i = 0; i < n; i++) {
            String t = trans != null && i < trans.length ? trans[i] : null;
            lines[i] = new Line(times[i], texts[i] == null ? "" : texts[i], t);
        }
        return new PortLrc("", null, lines);
    }

    private static Map<Long, String> parseMap(String text) {
        Map<Long, String> map = new TreeMap<>();
        for (String line : text.split("\\r?\\n")) {
            Matcher m = TAG.matcher(line);
            List<Long> times = new ArrayList<>();
            int end = 0;
            while (m.find()) {
                long min = Long.parseLong(m.group(1));
                long sec = Long.parseLong(m.group(2));
                long ms = 0;
                if (m.group(3) != null) {
                    String f = m.group(3);
                    ms = Long.parseLong(f.length() == 1 ? f + "00" : f.length() == 2 ? f + "0" : f);
                }
                times.add(min * 60000L + sec * 1000L + ms);
                end = m.end();
            }
            if (times.isEmpty()) {
                continue;
            }
            String body = line.substring(end).trim();
            for (Long t : times) {
                map.put(t, body);
            }
        }
        return map;
    }

    public int indexAt(long positionMs) {
        if (lines.length == 0) {
            return -1;
        }
        int lo = 0;
        int hi = lines.length - 1;
        int found = 0;
        while (lo <= hi) {
            int mid = (lo + hi) >>> 1;
            if (lines[mid].time <= positionMs) {
                found = mid;
                lo = mid + 1;
            } else {
                hi = mid - 1;
            }
        }
        return found;
    }

    public Line at(long positionMs) {
        if (lines.length == 0) {
            return null;
        }
        int lo = 0;
        int hi = lines.length - 1;
        int found = 0;
        while (lo <= hi) {
            int mid = (lo + hi) >>> 1;
            if (lines[mid].time <= positionMs) {
                found = mid;
                lo = mid + 1;
            } else {
                hi = mid - 1;
            }
        }
        return lines[found];
    }
}
