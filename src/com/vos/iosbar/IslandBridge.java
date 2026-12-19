package com.vos.iosbar;

import android.content.Context;
import android.content.Intent;
import android.graphics.Rect;
import android.util.Log;

import java.lang.reflect.Method;

import io.github.libxposed.api.XposedModule;
import io.github.libxposed.api.XposedInterface.ExceptionMode;

/** Runs in the :island process and forwards the island Rect to SystemUI. */
final class IslandBridge {
    private static final String TAG = "iOSBar";
    private static final String ACTION = "com.vos.iosbar.ISLAND_RECT";
    private static boolean hooked;
    private static XposedModule module;
    private static boolean blurHooked;

    private IslandBridge() {}

    static void install(XposedModule m, ClassLoader cl) {
        module = m;
        try {
            hookClass(module, cl.loadClass("com.vivo.island.utils.IslandNotifyHelper"));
        } catch (Throwable ignored) {
        }
        try {
            Method lc = ClassLoader.class.getDeclaredMethod("loadClass", String.class, boolean.class);
            module.hook(lc).setExceptionMode(ExceptionMode.PROTECTIVE).intercept(chain -> {
                Object r = chain.proceed();
                String n = String.valueOf(chain.getArg(0));
                if (r instanceof Class && n.contains("IslandNotifyHelper")) {
                    hookClass(module, (Class<?>) r);
                }
                if (r instanceof Class && n.contains("ContainerAnimatorCommon")) {
                    hookBlur((Class<?>) r);
                }
                return r;
            });
        } catch (Throwable t) {
            Log.w(TAG, "island classloader hook failed", t);
        }
    }

    private static void hookClass(XposedModule module, Class<?> c) {
        if (c == null || hooked) return;
        hooked = true;
        try {
            for (Method m : c.getDeclaredMethods()) {
                if (!m.getName().equals("sendTotalCallbackInfo")
                        && !m.getName().equals("sendCallbackInfo")) continue;
                Class<?>[] ps = m.getParameterTypes();
                int idx = -1;
                for (int i = 0; i < ps.length; i++) {
                    if (ps[i] == Rect.class) { idx = i; break; }
                }
                if (idx < 0) continue;
                final int ri = idx;
                module.hook(m).setExceptionMode(ExceptionMode.PROTECTIVE).intercept(chain -> {
                    try {
                        Object o = chain.getArg(ri);
                        if (o instanceof Rect) send((Rect) o);
                    } catch (Throwable ignored) {
                    }
                    return chain.proceed();
                });
                Log.i(TAG, "island rect hook: " + m.getName());
            }
        } catch (Throwable t) {
            Log.w(TAG, "island rect hook failed", t);
        }
    }

    /** Atom-island glass: vivo skips the blur material in some states. */
    private static void hookBlur(Class<?> c) {
        if (c == null || blurHooked) return;
        blurHooked = true;
        try {
            java.lang.reflect.Method m = c.getDeclaredMethod("updateBlurAppearance", boolean.class);
            m.setAccessible(true);
            module.hook(m).setExceptionMode(ExceptionMode.PROTECTIVE).intercept(chain -> {
                Object arg = chain.getArg(0);
                if (Conf.flag("island_glass", false) && Boolean.FALSE.equals(arg)) {
                    return chain.proceed(new Object[]{Boolean.TRUE});
                }
                return chain.proceed();
            });
            Log.i(TAG, "island glass hook installed");
        } catch (Throwable t) {
            Log.w(TAG, "island glass hook failed", t);
        }
    }

    private static void send(Rect r) {
        try {
            Context ctx = currentApp();
            if (ctx == null || r == null) return;
            Intent i = new Intent(ACTION).setPackage("com.android.systemui");
            i.putExtra("l", r.left);
            i.putExtra("t", r.top);
            i.putExtra("r", r.right);
            i.putExtra("b", r.bottom);
            ctx.sendBroadcast(i);
        } catch (Throwable ignored) {
        }
    }

    private static Context currentApp() {
        try {
            Class<?> at = Class.forName("android.app.ActivityThread");
            Object app = at.getMethod("currentApplication").invoke(null);
            return app instanceof Context ? (Context) app : null;
        } catch (Throwable ignored) {
            return null;
        }
    }
}
