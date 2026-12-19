package com.vos.iosbar;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;

import org.json.JSONArray;
import org.json.JSONObject;

import java.lang.reflect.Method;
import java.util.Locale;

import io.github.libxposed.api.XposedModule;

public final class PortWidgetLrc {
    private static final String NETEASE = "com.netease.cloudmusic";
    static volatile ClassLoader CL;
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static boolean hooked;
    private static volatile boolean publishing;
    private static volatile Method MGR_INSTANCE;
    private static volatile Method MGR_POS;
    private static volatile Method MGR_TRACK;
    private static volatile Method MGR_ARTIST;
    private static volatile Method MGR_STATE;
    private static volatile long lastPub;
    private static volatile long lastQuery;
    private static volatile String last;
    private static volatile String line = "";
    private static volatile long lineAt;

    private PortWidgetLrc() {
    }

    static synchronized void install(XposedModule m, ClassLoader cl) {
        if (hooked || cl == null) {
            return;
        }
        hooked = true;
        CL = cl;
        try {
            Class<?> d = Class.forName("com.vivo.musicwidgetmix.lrc.d", false, cl);
            for (Method mm : d.getDeclaredMethods()) {
                if (!"f".equals(mm.getName())) {
                    continue;
                }
                Class<?>[] p = mm.getParameterTypes();
                if (p.length != 2 || p[1] != String.class) {
                    continue;
                }
                m.hook(mm).intercept(chain -> {
                    String raw = null;
                    try {
                        Object a = chain.getArg(1);
                        if (a instanceof String) {
                            raw = (String) a;
                        }
                    } catch (Throwable ignored) {
                    }
                    Object r = chain.proceed();
                    if (raw != null) {
                        onRaw(raw);
                    }
                    return r;
                });
                PortLogx.i("widget lrc hook ok " + mm);
            }
            for (Method mm : d.getDeclaredMethods()) {
                if (!"h".equals(mm.getName()) || mm.getParameterCount() != 0) {
                    continue;
                }
                m.hook(mm).intercept(chain -> {
                    last = "";
                    return chain.proceed();
                });
                break;
            }
            hookLine(m, cl, d);
        } catch (Throwable t) {
            PortLogx.e("widget lrc hook failed", t);
        }
        hookHelper(m, cl);
        startPublisher();
    }

    private static void startPublisher() {
        if (publishing) {
            return;
        }
        publishing = true;
        MAIN.postDelayed(PortWidgetLrc::publishTick, 800L);
    }

    private static void publishTick() {
        try {
            publishNow();
        } catch (Throwable ignored) {
        }
        PortLogx.flush();
        if (publishing) {
            MAIN.postDelayed(PortWidgetLrc::publishTick, 1000L);
        }
    }

    private static void publishNow() {
        ClassLoader cl = CL;
        if (cl == null) {
            return;
        }
        try {
            if (MGR_INSTANCE == null) {
                Class<?> c = Class.forName("s4.d0", false, cl);
                MGR_INSTANCE = c.getMethod("J0");
                MGR_POS = c.getMethod("U0");
                MGR_TRACK = c.getMethod("X0", boolean.class);
                MGR_ARTIST = c.getMethod("F0", boolean.class);
                MGR_STATE = c.getMethod("T0");
            }
            Object inst = MGR_INSTANCE.invoke(null);
            if (inst == null) {
                return;
            }
            long pos = -1L;
            try {
                Object p = MGR_POS.invoke(inst);
                if (p instanceof Long) {
                    pos = ((Long) p).longValue();
                }
            } catch (Throwable ignored) {
            }
            int state = -1;
            try {
                Object s = MGR_STATE.invoke(inst);
                if (s instanceof Integer) {
                    state = ((Integer) s).intValue();
                }
            } catch (Throwable ignored) {
            }
            long now = System.currentTimeMillis();
            String title = "";
            try {
                Object t = MGR_TRACK.invoke(inst, true);
                if (t instanceof String) {
                    title = (String) t;
                }
            } catch (Throwable ignored) {
            }
            if (title.isEmpty() && now - lastQuery > 5000L) {
                lastQuery = now;
                try {
                    Object t = MGR_TRACK.invoke(inst, false);
                    if (t instanceof String) {
                        title = (String) t;
                    }
                } catch (Throwable ignored) {
                }
            }
            String artist = "";
            try {
                Object a = MGR_ARTIST.invoke(inst, true);
                if (a instanceof String) {
                    artist = (String) a;
                }
            } catch (Throwable ignored) {
            }
            boolean playing = state == 3 || state == 6;
            PortBridge.publishWidget(title, artist, pos, playing);
            if (now - lastPub > 5000L) {
                lastPub = now;
                PortLogx.d("widget pub title=" + title + " pos=" + pos + " state=" + state);
            }
        } catch (Throwable t) {
            PortLogx.i("widget pub absent " + t);
        }
    }

    private static void hookLine(XposedModule m, ClassLoader cl, Class<?> d) {
        try {
            for (Method mm : d.getDeclaredMethods()) {
                if (!"c".equals(mm.getName())) {
                    continue;
                }
                Class<?>[] p = mm.getParameterTypes();
                if (p.length != 1 || p[0] != long.class) {
                    continue;
                }
                Method text = null;
                try {
                    text = Class.forName("com.vivo.musicwidgetmix.lrc.c", false, cl)
                            .getMethod("a");
                } catch (Throwable ignored) {
                }
                final Method getText = text;
                m.hook(mm).intercept(chain -> {
                    Object r = chain.proceed();
                    if (r != null && getText != null) {
                        try {
                            Object t = getText.invoke(r);
                            if (t instanceof String) {
                                String v = ((String) t).trim();
                                if (!v.isEmpty() && !v.equals(line)) {
                                    line = v;
                                    lineAt = System.currentTimeMillis();
                                    PortBridge.publishLine(v);
                                }
                            }
                        } catch (Throwable ignored) {
                        }
                    }
                    return r;
                });
                PortLogx.i("widget line hook ok");
            }
        } catch (Throwable t) {
            PortLogx.i("widget line hook absent " + t);
        }
    }

    private static void hookHelper(XposedModule m, ClassLoader cl) {
        try {
            Class<?> helper = Class.forName("e5.b", false, cl);
            for (Method mm : helper.getDeclaredMethods()) {
                if (!"j".equals(mm.getName())) {
                    continue;
                }
                Class<?>[] p = mm.getParameterTypes();
                if (p.length != 4 || p[0] != String.class || p[1] != boolean.class
                        || p[2] != String.class || p[3] != String.class) {
                    continue;
                }
                m.hook(mm).intercept(chain -> {
                    String raw = null;
                    try {
                        Object a = chain.getArg(2);
                        if (a instanceof String) {
                            raw = (String) a;
                        }
                    } catch (Throwable ignored) {
                    }
                    Object r = chain.proceed();
                    if (raw != null) {
                        onRaw(raw);
                    }
                    return r;
                });
                PortLogx.i("widget lrc helper hook ok");
            }
        } catch (Throwable t) {
            PortLogx.i("widget lrc helper absent " + t);
        }
        try {
            Class<?> parser = Class.forName("com.vivo.musicwidgetmix.lrc.f", false, cl);
            for (Method mm : parser.getDeclaredMethods()) {
                if (!"c".equals(mm.getName())) {
                    continue;
                }
                Class<?>[] p = mm.getParameterTypes();
                if (p.length != 2 || p[0] != Context.class || p[1] != String.class) {
                    continue;
                }
                m.hook(mm).intercept(chain -> {
                    String raw = null;
                    try {
                        Object a = chain.getArg(1);
                        if (a instanceof String) {
                            raw = (String) a;
                        }
                    } catch (Throwable ignored) {
                    }
                    Object r = chain.proceed();
                    if (raw != null) {
                        onRaw(raw);
                    }
                    return r;
                });
                PortLogx.i("widget lrc parser hook ok");
            }
        } catch (Throwable t) {
            PortLogx.i("widget lrc parser absent " + t);
        }
    }

    static String line() {
        if (line.isEmpty() || System.currentTimeMillis() - lineAt > 15000L) {
            return "";
        }
        return line;
    }

    static void onRaw(String s) {
        if (s == null) {
            return;
        }
        String raw = s.trim();
        if (raw.isEmpty() || raw.equals(last)) {
            return;
        }
        last = raw;
        PortLrc lrc = parse(raw);
        if (lrc == null || lrc.lines.length == 0) {
            PortLogx.i("widget lrc miss len=" + raw.length() + " head=" + head(raw));
            return;
        }
        PortNowPlaying.lrc = lrc;
        PortLogx.i("widget lrc ok " + lrc.lines.length + " lines head=" + head(raw));
        PortBridge.publishLrc(raw);
    }

    static PortLrc parse(String s) {
        try {
            if (s.startsWith(NETEASE)) {
                PortLrc l = netease(s.substring(NETEASE.length()));
                if (l != null) {
                    return l;
                }
            }
            int i = s.indexOf("{\"lyricLines\"");
            if (i < 0) {
                i = s.indexOf("{\"songId\"");
            }
            if (i >= 0) {
                PortLrc l = netease(s.substring(i));
                if (l != null) {
                    return l;
                }
            }
            return PortLrc.parse(s, null);
        } catch (Throwable t) {
            PortLogx.e("widget lrc parse", t);
            return null;
        }
    }

    private static PortLrc netease(String json) {
        try {
            JSONObject root = new JSONObject(json.substring(json.indexOf('{')));
            JSONArray arr = root.optJSONArray("lyricLines");
            if (arr == null || arr.length() == 0) {
                return null;
            }
            StringBuilder sb = new StringBuilder();
            for (int k = 0; k < arr.length(); k++) {
                JSONObject o = arr.optJSONObject(k);
                if (o == null) {
                    continue;
                }
                String c = o.optString("content", "");
                long st = o.optLong("startTime", -1);
                if (st < 0 || TextUtils.isEmpty(c.trim())) {
                    continue;
                }
                long mmv = st / 60000L;
                long sec = (st % 60000L) / 1000L;
                long ms = st % 1000L;
                sb.append('[').append(String.format(Locale.US, "%02d", mmv))
                        .append(':').append(String.format(Locale.US, "%02d", sec))
                        .append('.').append(String.format(Locale.US, "%03d", ms))
                        .append(']').append(c).append('\n');
            }
            if (sb.length() == 0) {
                return null;
            }
            return PortLrc.parse(sb.toString(), null);
        } catch (Throwable t) {
            return null;
        }
    }

    private static String head(String s) {
        String one = s.replace('\n', '|');
        return one.length() > 60 ? one.substring(0, 60) : one;
    }
}
