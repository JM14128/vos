package com.vos.iosbar;

import android.app.Application;
import android.content.ContentResolver;
import android.provider.Settings;

public final class PortConfig {
    public static final String KEY_ENABLED = "atomiclyric_enabled";
    public static final String KEY_WIDTH = "atomiclyric_width_dp";
    public static final String KEY_LEFT = "atomiclyric_left_mode";
    public static final String KEY_RIGHT = "atomiclyric_right_mode";
    public static final String KEY_NEXT = "atomiclyric_next_line";
    public static final String KEY_WAVE = "atomiclyric_wave";
    public static final String KEY_FONT = "atomiclyric_font_dp";
    public static final String KEY_SCALE = "atomiclyric_line_scale";
    public static final String KEY_SCROLL = "atomiclyric_scroll";
    public static final String KEY_LOG_LEVEL = "atomiclyric_log_level";
    public static final String KEY_ALIVE = "atomiclyric_alive";
    public static final String KEY_MODE_VER = "atomiclyric_mode_ver";
    public static final String KEY_MODE = "atomiclyric_lyric_mode";
    public static final String KEY_COLOR = "atomiclyric_color";
    public static final String KEY_WEIGHT = "atomiclyric_weight";
    public static final String KEY_ITALIC = "atomiclyric_italic";
    public static final String KEY_ANIM = "atomiclyric_anim";
    public static final String KEY_ANIM_SPEED = "atomiclyric_anim_speed";
    public static final String KEY_SPEED = "atomiclyric_scroll_speed";
    public static final String KEY_DELAY = "atomiclyric_scroll_delay";
    public static final String KEY_LOOP = "atomiclyric_scroll_loop";
    public static final String KEY_LOOP_GAP = "atomiclyric_scroll_gap";
    public static final String KEY_STOP_END = "atomiclyric_scroll_stop_end";
    public static final String KEY_TRANS = "atomiclyric_trans";
    public static final String KEY_RIGHT_INSET = "atomiclyric_right_inset";
    public static final String KEY_FADE_EDGE = "atomiclyric_fade_edge";
    public static final String KEY_FADE_LEN = "atomiclyric_fade_len";

    private PortConfig() {
    }

    private static volatile ContentResolver sResolver;

    static ContentResolver resolver() {
        ContentResolver r = sResolver;
        if (r != null) {
            return r;
        }
        try {
            Object app = Class.forName("android.app.ActivityThread")
                    .getMethod("currentApplication")
                    .invoke(null);
            if (app instanceof Application) {
                r = ((Application) app).getContentResolver();
                sResolver = r;
            }
            return r;
        } catch (Throwable t) {
            return null;
        }
    }

    private static final java.util.concurrent.ConcurrentHashMap<String, long[]> CACHE =
            new java.util.concurrent.ConcurrentHashMap<>();

    private static final String CFG_DIR = "/sdcard/Android/data/com.enddream.atomiclyric/files";

    private static volatile java.util.Map<String, Integer> FILE_CFG;
    private static volatile long FILE_AT = -1L;
    private static volatile long FILE_CHECK;

    private static java.util.Map<String, Integer> fileCfg() {
        long now = android.os.SystemClock.elapsedRealtime();
        if (FILE_CFG != null && now - FILE_CHECK < 1000L) {
            return FILE_CFG;
        }
        FILE_CHECK = now;
        java.io.File f = new java.io.File(CFG_DIR, "cfg.txt");
        long t = f.exists() ? f.lastModified() : 0L;
        if (FILE_CFG != null && t == FILE_AT) {
            return FILE_CFG;
        }
        java.util.Map<String, Integer> m = new java.util.HashMap<>();
        try {
            if (t > 0) {
                byte[] buf = new byte[(int) Math.min(f.length(), 32768L)];
                java.io.FileInputStream in = new java.io.FileInputStream(f);
                int off = 0;
                while (off < buf.length) {
                    int n = in.read(buf, off, buf.length - off);
                    if (n <= 0) {
                        break;
                    }
                    off += n;
                }
                in.close();
                for (String line : new String(buf, 0, off, java.nio.charset.StandardCharsets.UTF_8).split("\r?\n")) {
                    int i = line.indexOf('=');
                    if (i <= 0) {
                        continue;
                    }
                    try {
                        m.put(line.substring(0, i).trim(), Integer.parseInt(line.substring(i + 1).trim()));
                    } catch (Throwable ignored) {
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        FILE_CFG = m;
        FILE_AT = t;
        return m;
    }

    public interface Source {
        int getInt(String key, int def);
    }

    private static volatile Source sSource;
    private static volatile android.content.SharedPreferences REMOTE;

    public static void setSource(Source s) {
        sSource = s;
        CACHE.clear();
    }

    public static void setRemote(android.content.SharedPreferences p) {
        REMOTE = p;
        CACHE.clear();
    }

    public static int getInt(String key, int def) {
        Source s = sSource;
        if (s != null) {
            try {
                return s.getInt(key, def);
            } catch (Throwable ignored) {
            }
        }
        long now = android.os.SystemClock.elapsedRealtime();
        long[] hit = CACHE.get(key);
        if (hit != null && now - hit[1] < 1500L) {
            return (int) hit[0];
        }
        android.content.SharedPreferences rp = REMOTE;
        if (rp != null) {
            try {
                int v = rp.getInt(key, Integer.MIN_VALUE);
                if (v != Integer.MIN_VALUE) {
                    CACHE.put(key, new long[]{v, now});
                    return v;
                }
            } catch (Throwable ignored) {
            }
        }
        Integer file = fileCfg().get(key);
        if (file != null) {
            CACHE.put(key, new long[]{file, now});
            return file;
        }
        ContentResolver cr = resolver();
        if (cr == null) {
            return def;
        }
        try {
            int v = Settings.Global.getInt(cr, key, def);
            CACHE.put(key, new long[]{v, now});
            return v;
        } catch (Throwable t) {
            return def;
        }
    }

    static int getInt(ContentResolver cr, String key, int def) {
        if (cr == null) {
            return def;
        }
        try {
            return Settings.Global.getInt(cr, key, def);
        } catch (Throwable t) {
            return def;
        }
    }

    public static boolean enabled() {
        return getInt(KEY_ENABLED, 1) == 1;
    }

    private static boolean migrated() {
        return getInt(KEY_MODE_VER, 0) >= 2;
    }

    private static int mapOld(int v) {
        switch (v) {
            case 1:
                return 1;
            case 2:
                return 2;
            case 3:
                return 4;
            case 4:
                return 5;
            case 5:
                return 7;
            default:
                return 0;
        }
    }

    public static void migrate(ContentResolver cr) {
        if (cr == null) {
            return;
        }
        if (getInt(cr, KEY_MODE_VER, 0) >= 2) {
            return;
        }
        try {
            Settings.Global.putInt(cr, KEY_LEFT, mapOld(getInt(cr, KEY_LEFT, 4)));
            Settings.Global.putInt(cr, KEY_RIGHT, mapOld(getInt(cr, KEY_RIGHT, 5)));
            Settings.Global.putInt(cr, KEY_MODE_VER, 2);
        } catch (Throwable ignored) {
        }
    }

    public static int leftMode() {
        if (!migrated()) {
            return mapOld(getInt(KEY_LEFT, 4));
        }
        return getInt(KEY_LEFT, 5);
    }

    public static int rightMode() {
        if (!migrated()) {
            return mapOld(getInt(KEY_RIGHT, 5));
        }
        return getInt(KEY_RIGHT, 7);
    }

    public static boolean nextLine() {
        return getInt(KEY_NEXT, 1) == 1;
    }

    public static boolean wave() {
        return getInt(KEY_WAVE, 0) == 1;
    }

    public static int fontDp() {
        int v = getInt(KEY_FONT, 9);
        if (v < 7) {
            v = 7;
        }
        if (v > 16) {
            v = 16;
        }
        return v;
    }

    public static int scalePct() {
        int v = getInt(KEY_SCALE, 80);
        if (v < 50) {
            v = 50;
        }
        if (v > 100) {
            v = 100;
        }
        return v;
    }

    public static float lineScale() {
        return scalePct() / 100f;
    }

    public static boolean scroll() {
        return getInt(KEY_SCROLL, 0) == 1;
    }

    public static int width() {
        return 0;
    }

    public static int mode() {
        return getInt(KEY_MODE, 0);
    }

    public static int color() {
        return getInt(KEY_COLOR, 0);
    }

    public static int weight() {
        return getInt(KEY_WEIGHT, 0);
    }

    public static boolean italic() {
        return getInt(KEY_ITALIC, 0) == 1;
    }


    public static int anim() {
        return getInt(KEY_ANIM, 1);
    }

    public static int speed() {
        int v = getInt(KEY_SPEED, 30);
        if (v < 10) {
            v = 10;
        }
        if (v > 120) {
            v = 120;
        }
        return v;
    }

    public static int delayMs() {
        int v = getInt(KEY_DELAY, 1500);
        if (v < 0) {
            v = 0;
        }
        if (v > 5000) {
            v = 5000;
        }
        return v;
    }

    public static boolean loop() {
        return getInt(KEY_LOOP, 0) == 1;
    }

    public static int loopGap() {
        int v = getInt(KEY_LOOP_GAP, 1000);
        if (v < 0) {
            v = 0;
        }
        if (v > 5000) {
            v = 5000;
        }
        return v;
    }

    public static boolean stopAtEnd() {
        return getInt(KEY_STOP_END, 1) == 1;
    }

    public static boolean trans() {
        return getInt(KEY_TRANS, 0) == 1;
    }

    public static int logLevel() {
        return getInt(KEY_LOG_LEVEL, 2);
    }

    /** 滚动时两侧文字渐隐（上游默认开）。 */
    public static boolean fadeEdge() {
        return getInt(KEY_FADE_EDGE, 1) != 0;
    }

    /** 渐隐宽度 dp，上游 clamp 到 2..30。 */
    public static int fadeLen() {
        int v = getInt(KEY_FADE_LEN, 2);
        return Math.max(2, Math.min(30, v));
    }

    public static int rightInset() {
        int v = getInt(KEY_RIGHT_INSET, 10);
        if (v < 0) {
            v = 0;
        }
        if (v > 120) {
            v = 120;
        }
        return v;
    }
}
