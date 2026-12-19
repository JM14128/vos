package com.vos.iosbar;

/** 移植版日志：写进我们的诊断文件（受“记录诊断日志”开关控制，做时间节流）。 */
final class PortLogx {
    private static long last;

    private static void put(String level, String s) {
        if (!Conf.flag("island_glass_debug", false)) {
            return;
        }
        long now = android.os.SystemClock.uptimeMillis();
        if (now - last < 200) return;
        last = now;
        IslandGlass.always("port " + level + ": " + s);
    }

    static void i(String s) { put("i", s); }
    static void w(String s) { put("w", s); }
    static void e(String s) { put("e", s); }
    static void e(String s, Throwable t) { put("e", s + " " + t); }
    static void d(String s) { put("d", s); }
    static void flush() {}
}
