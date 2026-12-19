package com.vos.iosbar;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.RectF;
import android.util.LruCache;

import java.io.InputStream;
import java.util.Locale;

/** Apple SF Symbols cellularbars, split into 0..4 level images. */
final class SignalAssets {
    private static final LruCache<String, Bitmap> CACHE = new LruCache<>(10);

    private SignalAssets() {}

    static boolean draw(Canvas c, float x, float cy, float u, StatusState st,
                        boolean lightScene) {
        int count = Math.max(0, Math.min(2, st.simCount));
        if (count == 0) return true;
        boolean dual = count >= 2;
        float rowW = (dual ? 17.6f : 22.76f) * u;
        float rowH = (dual ? 7.4f : 14.4f) * u;
        float gap = dual ? 1.4f * u : 0f;
        float total = dual ? rowH * 2f + gap : rowH;
        float top = cy - total / 2f;

        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        for (int row = 0; row < count; row++) {
            int level = st.simInService[row] ? Math.max(0, Math.min(4, st.signal[row])) : 0;
            Bitmap b = get(level, lightScene);
            if (b == null) return false;
            float rowTop = top + row * (rowH + gap);
            c.drawBitmap(b, null, new RectF(x, rowTop, x + rowW, rowTop + rowH), p);
        }
        return true;
    }

    /** Dual SIM: the real vivo two-row icon (bars on top, dots below). */
    static boolean drawDual(Canvas c, float x, float cy, float u, StatusState st,
                            int fg) {
        int topIdx = Math.max(0, Math.min(1, st.dataSim));
        int botIdx = 1 - topIdx;
        int topLv = st.simInService[topIdx] ? Math.max(0, Math.min(4, st.signal[topIdx])) : 0;
        int botLv = st.simInService[botIdx] ? Math.max(0, Math.min(4, st.signal[botIdx])) : 0;
        Bitmap top = getNative(topLv);
        Bitmap bot = getNative(botLv);
        if (top == null || bot == null) return false;

        float w = 25.2f * u;
        float h = 20.0f * u;
        float topY = cy - h / 2f;
        RectF dst = new RectF(x, topY, x + w, topY + h);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        p.setColorFilter(new PorterDuffColorFilter(fg, PorterDuff.Mode.SRC_IN));
        // Native rows split at y=32/58: bars above, dots below.
        int save = c.save();
        c.clipRect(dst.left, dst.top, dst.right, topY + h * 32f / 58f);
        c.drawBitmap(top, null, dst, p);
        c.restoreToCount(save);
        save = c.save();
        c.clipRect(dst.left, topY + h * 32f / 58f, dst.right, dst.bottom);
        c.drawBitmap(bot, null, dst, p);
        c.restoreToCount(save);
        return true;
    }

    private static Bitmap getNative(int level) {
        int lv = Math.max(0, Math.min(4, level));
        String key = "vivo" + lv;
        Bitmap cached = CACHE.get(key);
        if (cached != null) return cached;
        String path = String.format(Locale.US,
                "assets/signal/vivo/vivo_signal_strength_%d.png", lv);
        try {
            InputStream in = ModuleAssets.open(path);
            if (in == null) return null;
            Bitmap b = BitmapFactory.decodeStream(in);
            in.close();
            if (b != null) CACHE.put(key, b);
            return b;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static Bitmap get(int level, boolean lightScene) {
        int lv = Math.max(0, Math.min(4, level));
        String dir = lightScene ? "color" : "white";
        String key = dir + lv;
        Bitmap cached = CACHE.get(key);
        if (cached != null) return cached;

        String path = String.format(Locale.US, "assets/signal/sf/%s/%d.png", dir, lv);
        try {
            InputStream in = ModuleAssets.open(path);
            if (in == null) return null;
            Bitmap b = BitmapFactory.decodeStream(in);
            in.close();
            if (b != null) CACHE.put(key, b);
            return b;
        } catch (Throwable ignored) {
            return null;
        }
    }
}
