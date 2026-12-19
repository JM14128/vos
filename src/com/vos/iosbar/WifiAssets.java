package com.vos.iosbar;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.util.LruCache;

import java.io.InputStream;
import java.util.Locale;

/** Apple SF Symbols Wi-Fi level images, with matching light/dark sets. */
final class WifiAssets {
    private static final LruCache<String, Bitmap> CACHE = new LruCache<>(8);

    private WifiAssets() {}

    static boolean draw(Canvas c, RectF dst, int level, boolean lightScene) {
        Bitmap b = get(level, lightScene);
        if (b == null) return false;
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        c.drawBitmap(b, null, dst, p);
        return true;
    }

    static float aspect(int level, boolean lightScene) {
        Bitmap b = get(level, lightScene);
        if (b == null || b.getHeight() == 0) return 18.3f / 14.4f;
        return (float) b.getWidth() / b.getHeight();
    }

    private static Bitmap cropAlpha(Bitmap b) {
        int w = b.getWidth(), h = b.getHeight();
        int[] px = new int[w * h];
        b.getPixels(px, 0, w, 0, 0, w, h);
        int minX = w, minY = h, maxX = -1, maxY = -1;
        for (int y = 0; y < h; y++) {
            int row = y * w;
            for (int x = 0; x < w; x++) {
                if ((px[row + x] >>> 24) > 8) {
                    if (x < minX) minX = x;
                    if (x > maxX) maxX = x;
                    if (y < minY) minY = y;
                    if (y > maxY) maxY = y;
                }
            }
        }
        if (maxX < 0 || maxY < 0) return b;
        return Bitmap.createBitmap(b, minX, minY, maxX - minX + 1, maxY - minY + 1);
    }

    private static Bitmap get(int level, boolean lightScene) {
        int lv = Math.max(0, Math.min(3, level));
        String dir = lightScene ? "color" : "white";
        String key = dir + lv;
        Bitmap cached = CACHE.get(key);
        if (cached != null) return cached;

        String path = String.format(Locale.US, "assets/wifi/sf/%s/%d.png", dir, lv);
        try {
            InputStream in = ModuleAssets.open(path);
            if (in == null) {
                // Fallback for older packages that still carry the vivo set.
                in = ModuleAssets.open(String.format(Locale.US,
                        "assets/wifi/%s/%d.png", dir, lv));
            }
            if (in == null) return null;
            Bitmap b = BitmapFactory.decodeStream(in);
            in.close();
            if (b != null) {
                b = cropAlpha(b);
                CACHE.put(key, b);
            }
            return b;
        } catch (Throwable ignored) {
            return null;
        }
    }
}
