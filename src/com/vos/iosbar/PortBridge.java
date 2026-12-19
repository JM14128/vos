package com.vos.iosbar;

import android.content.ContentResolver;
import android.provider.Settings;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;

public final class PortBridge {
    public static final String K_LRC = "atomiclyric_cur_lrc";
    public static final String K_LRC_STAMP = "atomiclyric_cur_lrc_stamp";
    public static final String K_WLINE = "atomiclyric_cur_wline";
    public static final String K_WLINE_STAMP = "atomiclyric_cur_wline_stamp";
    public static final String K_W_TITLE = "atomiclyric_w_title";
    public static final String K_W_ARTIST = "atomiclyric_w_artist";
    public static final String K_W_POS = "atomiclyric_w_pos";
    public static final String K_W_POS_AT = "atomiclyric_w_pos_at";
    public static final String K_W_PLAYING = "atomiclyric_w_playing";

    private static final String DIR = "/sdcard/Android/data/com.enddream.atomiclyric/files";
    private static volatile String lastLrc = "";
    private static volatile String lastLine = "";
    private static volatile long lastLineAt;
    private static volatile String wTitle = "";
    private static volatile String wArtist = "";
    private static volatile long wPos = -1L;
    private static volatile long wPosAt;
    private static volatile boolean wPlaying;

    private PortBridge() {
    }

    static String read(String key) {
        ContentResolver cr = PortConfig.resolver();
        if (cr == null) {
            return "";
        }
        try {
            String v = Settings.Global.getString(cr, key);
            return v == null ? "" : v;
        } catch (Throwable t) {
            return "";
        }
    }

    static long readLong(String key) {
        ContentResolver cr = PortConfig.resolver();
        if (cr == null) {
            return 0L;
        }
        try {
            return Settings.Global.getLong(cr, key, 0L);
        } catch (Throwable t) {
            return 0L;
        }
    }

    static void writeLong(String key, long value) {
        ContentResolver cr = PortConfig.resolver();
        if (cr == null) {
            return;
        }
        try {
            Settings.Global.putLong(cr, key, value);
        } catch (Throwable ignored) {
        }
    }

    static void publishWidget(String title, String artist, long pos, boolean playing) {
        ContentResolver cr = PortConfig.resolver();
        try {
            if (title != null && !title.isEmpty()) {
                wTitle = title;
            }
            if (artist != null && !artist.isEmpty()) {
                wArtist = artist;
            }
            if (pos >= 0) {
                wPos = pos;
                wPosAt = System.currentTimeMillis();
                wPlaying = playing;
            }
            if (cr != null) {
                Settings.Global.putString(cr, K_W_TITLE, wTitle);
                Settings.Global.putString(cr, K_W_ARTIST, wArtist);
                Settings.Global.putLong(cr, K_W_POS, wPos);
                Settings.Global.putLong(cr, K_W_POS_AT, wPosAt);
                Settings.Global.putInt(cr, K_W_PLAYING, wPlaying ? 1 : 0);
            }
        } catch (Throwable ignored) {
        }
    }

    static void publishLine(String text) {
        if (text == null || text.isEmpty() || text.equals(lastLine)) {
            return;
        }
        ContentResolver cr = PortConfig.resolver();
        if (cr == null) {
            return;
        }
        try {
            lastLine = text;
            lastLineAt = System.currentTimeMillis();
            Settings.Global.putString(cr, K_WLINE, text);
            Settings.Global.putLong(cr, K_WLINE_STAMP, lastLineAt);
        } catch (Throwable ignored) {
        }
    }

    static void publishLrc(String raw) {
        if (raw == null || raw.isEmpty() || raw.equals(lastLrc)) {
            return;
        }
        ContentResolver cr = PortConfig.resolver();
        if (cr == null) {
            return;
        }
        try {
            lastLrc = raw;
            Settings.Global.putString(cr, K_LRC, raw);
            Settings.Global.putLong(cr, K_LRC_STAMP, System.currentTimeMillis());
        } catch (Throwable t) {
            PortLogx.e("bridge lrc failed", t);
        }
    }

    static String readLrcFile() {
        for (String p : new String[]{DIR + "/lrc.txt"}) {
            try {
                File f = new File(p);
                if (!f.exists() || f.length() == 0) {
                    continue;
                }
                byte[] buf = new byte[(int) Math.min(f.length(), 65536L)];
                try (FileInputStream in = new FileInputStream(f)) {
                    int off = 0;
                    while (off < buf.length) {
                        int n = in.read(buf, off, buf.length - off);
                        if (n <= 0) {
                            break;
                        }
                        off += n;
                    }
                    return new String(buf, 0, off, StandardCharsets.UTF_8);
                }
            } catch (Throwable ignored) {
            }
        }
        return "";
    }

    static long lrcFileTime() {
        for (String p : new String[]{DIR + "/lrc.txt"}) {
            try {
                File f = new File(p);
                if (f.exists() && f.length() > 0) {
                    return f.lastModified();
                }
            } catch (Throwable ignored) {
            }
        }
        return 0L;
    }

    static void writeLrcFile(String raw) {
        try {
            File d = new File(DIR);
            if (!d.exists() && !d.mkdirs()) {
                return;
            }
            try (FileOutputStream out = new FileOutputStream(new File(d, "lrc.txt"))) {
                out.write(raw.getBytes(StandardCharsets.UTF_8));
            }
        } catch (Throwable ignored) {
        }
    }
}
