package com.vos.iosbar;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.RectF;

import java.io.InputStream;

/** Apple SF Symbols location.fill; tinted to the current status-bar foreground. */
final class LocationAssets {
    private static final String PATH = "assets/location/location.png";
    private static volatile Bitmap bitmap;
    private static volatile boolean loaded;

    private LocationAssets() {}

    static boolean draw(Canvas c, RectF dst, int fg) {
        Bitmap b = get();
        if (b == null) return false;
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        p.setColorFilter(new PorterDuffColorFilter(fg, PorterDuff.Mode.SRC_IN));
        c.drawBitmap(b, null, dst, p);
        return true;
    }

    private static Bitmap get() {
        if (!loaded) {
            synchronized (LocationAssets.class) {
                if (!loaded) {
                    try {
                        InputStream in = ModuleAssets.open(PATH);
                        if (in != null) {
                            bitmap = BitmapFactory.decodeStream(in);
                            in.close();
                        }
                    } catch (Throwable ignored) {
                    }
                    loaded = true;
                }
            }
        }
        return bitmap;
    }
}
