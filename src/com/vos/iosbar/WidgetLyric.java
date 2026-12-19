package com.vos.iosbar;

import java.lang.reflect.Method;

import io.github.libxposed.api.XposedInterface;
import io.github.libxposed.api.XposedModule;

/**
 * 备用歌词源（思路来自 Origin AtomicLyric 的 WidgetLrc，GPL-3.0）：
 * vivo 自己的音乐小组件会解析出一份完整歌词，这里钩它的解析函数把原文捞出来，
 * 直接喂给岛里的歌词引擎，省掉联网搜词和同名错配。
 */
final class WidgetLyric {
    private WidgetLyric() {}

    private static String last = "";

    static void install(XposedModule m, ClassLoader cl) {
        hookParser(m, cl, "com.vivo.musicwidgetmix.lrc.d", "f");
        hookParser(m, cl, "com.vivo.musicwidgetmix.lrc.f", "c");
    }

    private static void hookParser(XposedModule m, ClassLoader cl, String cls, String name) {
        try {
            Class<?> c = Class.forName(cls, false, cl);
            for (Method mm : c.getDeclaredMethods()) {
                if (!name.equals(mm.getName())) continue;
                Class<?>[] p = mm.getParameterTypes();
                if (p.length != 2 || p[1] != String.class) continue;
                m.hook(mm).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept(chain -> {
                    String raw = null;
                    try {
                        Object a = chain.getArg(1);
                        if (a instanceof String) raw = (String) a;
                    } catch (Throwable ignored) {
                    }
                    Object r = chain.proceed();
                    if (raw != null) onRaw(raw);
                    return r;
                });
                IslandGlass.note("widget lrc hook ok " + cls + "#" + name);
                return;
            }
            IslandGlass.note("widget lrc method absent " + cls + "#" + name);
        } catch (Throwable t) {
            IslandGlass.note("widget lrc absent " + cls + " " + t);
        }
    }

    static void onRaw(String s) {
        try {
            String raw = s.trim();
            if (raw.isEmpty() || raw.equals(last)) return;
            last = raw;
            int n = IslandLyrics.useExternalLrc(raw);
            IslandGlass.always("widget lrc lines=" + n + " head="
                    + (raw.length() > 16 ? raw.substring(0, 16) : raw));
        } catch (Throwable t) {
            IslandGlass.note("widget lrc feed failed " + t);
        }
    }
}
