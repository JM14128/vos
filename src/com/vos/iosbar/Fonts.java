package com.vos.iosbar;

import android.content.Context;
import android.graphics.Typeface;
import android.util.Log;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;

/** Loads bundled SF Pro Text inside SystemUI, with Inter / system fallbacks. */
final class Fonts {
    private static final String TAG = "iOSBar";
    private static final String SEMI = "assets/fonts/SF-Pro-Text-Semibold.otf";
    private static final String BOLD = "assets/fonts/SF-Pro-Text-Bold.otf";
    private static final String INTER = "assets/fonts/InterVariable.ttf";
    private static volatile Typeface semi;
    private static volatile Typeface bold;

    private Fonts() {}

    static Typeface semibold(Context c) {
        Typeface t = semi;
        if (t != null) return t;
        synchronized (Fonts.class) {
            if (semi != null) return semi;
            semi = load(c, SEMI, "iosbar_sf_semi_v1.otf", "'wght' 600");
            if (semi == null) semi = load(c, INTER, "iosbar_inter_v1.ttf", "'wght' 600");
            if (semi == null) semi = Typeface.create("sans-serif-medium", Typeface.NORMAL);
            return semi;
        }
    }

    static Typeface bold(Context c) {
        Typeface t = bold;
        if (t != null) return t;
        synchronized (Fonts.class) {
            if (bold != null) return bold;
            bold = load(c, BOLD, "iosbar_sf_bold_v1.otf", "'wght' 700");
            if (bold == null) bold = semibold(c);
            return bold;
        }
    }

    private static final java.util.HashMap<Integer, Typeface> VARS = new java.util.HashMap<>();

    /** InterVariable 的任意字重（电量数字用）。 */
    static Typeface variable(Context c, int wght) {
        synchronized (VARS) {
            Typeface t = VARS.get(wght);
            if (t != null) return t;
            t = load(c, INTER, "iosbar_inter_v_" + wght + ".ttf", "'wght' " + wght);
            if (t == null) t = bold(c);
            VARS.put(wght, t);
            return t;
        }
    }

    private static Typeface load(Context c, String asset, String name, String variation) {
        try {
            InputStream in = ModuleAssets.open(asset);
            if (in == null) return null;
            File f = new File(c.getCacheDir(), name);
            if (!f.exists() || f.length() < 10000) {
                FileOutputStream out = new FileOutputStream(f);
                byte[] buf = new byte[32768];
                int n;
                while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                out.close();
            }
            in.close();
            try {
                Typeface v = new Typeface.Builder(f)
                        .setFontVariationSettings(variation)
                        .build();
                if (v != null) return v;
            } catch (Throwable ignored) {
            }
            return Typeface.createFromFile(f);
        } catch (Throwable t) {
            Log.w(TAG, "font unavailable: " + asset, t);
            return null;
        }
    }
}
