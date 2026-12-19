package com.joelau.notifyisland.charging;

import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;

/**
 * Minimal reflection helpers replacing the de.robv XposedHelpers surface used by the
 * imported charging island code. libxposed ships no reflection bridge, so every field/method
 * is resolved once and cached by the caller; failures are wrapped as {@link RuntimeException}
 * to keep the hook lambdas readable.
 */
final class Refl {
    private Refl() {}

    static Class<?> cls(ClassLoader cl, String name) {
        try { return Class.forName(name, false, cl); }
        catch (ClassNotFoundException e) { throw new RuntimeException(e); }
    }

    static Method method(Class<?> c, String name, Class<?>... params) {
        for (Class<?> t = c; t != null; t = t.getSuperclass()) {
            try { Method m = t.getDeclaredMethod(name, params); m.setAccessible(true); return m; }
            catch (NoSuchMethodException ignored) { }
        }
        throw new RuntimeException("method " + name);
    }

    static Method looseMethod(Class<?> c, String name, int paramCount) {
        for (Class<?> t = c; t != null; t = t.getSuperclass()) {
            for (Method m : t.getDeclaredMethods()) {
                if (m.getName().equals(name) && m.getParameterCount() == paramCount) {
                    m.setAccessible(true);
                    return m;
                }
            }
        }
        throw new RuntimeException("loose method " + name);
    }

    static Method declared(Class<?> c, String name, Class<?>... params) {
        try {
            Method m = c.getDeclaredMethod(name, params);
            m.setAccessible(true);
            return m;
        } catch (NoSuchMethodException e) { throw new RuntimeException(e); }
    }

    static Field field(Class<?> c, String name) {
        for (Class<?> t = c; t != null; t = t.getSuperclass()) {
            try { Field f = t.getDeclaredField(name); f.setAccessible(true); return f; }
            catch (NoSuchFieldException ignored) { }
        }
        throw new RuntimeException("field " + name);
    }

    static Object get(Object o, Field f) {
        try { return f.get(o); } catch (IllegalAccessException e) { throw new RuntimeException(e); }
    }

    static void set(Object o, Field f, Object v) {
        try { f.set(o, v); } catch (IllegalAccessException e) { throw new RuntimeException(e); }
    }

    static boolean getBool(Object o, Field f) {
        try { return f.getBoolean(o); } catch (IllegalAccessException e) { throw new RuntimeException(e); }
    }

    static void setBool(Object o, Field f, boolean v) {
        try { f.setBoolean(o, v); } catch (IllegalAccessException e) { throw new RuntimeException(e); }
    }

    static int getInt(Object o, Field f) {
        try { return f.getInt(o); } catch (IllegalAccessException e) { throw new RuntimeException(e); }
    }

    static void setInt(Object o, Field f, int v) {
        try { f.setInt(o, v); } catch (IllegalAccessException e) { throw new RuntimeException(e); }
    }

    static float getFloat(Object o, Field f) {
        try { return f.getFloat(o); } catch (IllegalAccessException e) { throw new RuntimeException(e); }
    }

    static void setFloat(Object o, Field f, float v) {
        try { f.setFloat(o, v); } catch (IllegalAccessException e) { throw new RuntimeException(e); }
    }

    static long getLong(Object o, Field f) {
        try { return f.getLong(o); } catch (IllegalAccessException e) { throw new RuntimeException(e); }
    }

    static Object invoke(Object o, Method m, Object... args) {
        try { return m.invoke(o, args); }
        catch (IllegalAccessException | InvocationTargetException e) { throw new RuntimeException(e); }
    }

    static Object invokeStatic(Method m, Object... args) {
        try { return m.invoke(null, args); }
        catch (IllegalAccessException | InvocationTargetException e) { throw new RuntimeException(e); }
    }

    static Object staticField(Field f) {
        try { return f.get(null); } catch (IllegalAccessException e) { throw new RuntimeException(e); }
    }
}
