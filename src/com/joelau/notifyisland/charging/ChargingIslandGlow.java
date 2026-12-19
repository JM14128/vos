package com.joelau.notifyisland.charging;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.view.ViewParent;
import android.view.animation.LinearInterpolator;
import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Method;

/** Fast-charge halo painted over the native capsule once the native PAG finishes. */
final class ChargingIslandGlow {
    private static final float BOLT_INSET_HEIGHT_RATIO = 0.57f;
    private static final float HALO_PEAK_PHASE = 0.43f;
    private static final long NATIVE_PLAYBACK_CHECK_MS = 32;
    private static final long PERIOD_MS = 2000;
    private static ValueAnimator animation;
    private static Class<?> containerClass;
    private static boolean fastCharging;
    private static boolean startQueued;
    private static final RectF BOUNDS = new RectF();
    private static final Paint PAINT = new Paint(1);
    private static final Matrix MATRIX = new Matrix();
    private static final RadialGradient HALO = new RadialGradient(0, 0, 1,
            new int[]{-788532049, -1493187286, 855617035, 16756235},
            new float[]{0f, 0.24f, 0.55f, 1f}, Shader.TileMode.CLAMP);
    private static final RadialGradient WAVE = new RadialGradient(0, 0, 1,
            new int[]{16759351, 16759351, -2080392649, -1634213811, 2017039359, 3773439},
            new float[]{0f, 0.63f, 0.78f, 0.85f, 0.93f, 1f}, Shader.TileMode.CLAMP);
    private static WeakReference<Object> nativeGlow = new WeakReference<>(null);

    private static Field fPagView, fStateController, fDisplayController, fContainerAnimator;

    private ChargingIslandGlow() {}

    private static Method method(Object owner, String name, Class<?>... params) {
        try {
            Method m = owner.getClass().getMethod(name, params);
            m.setAccessible(true);
            return m;
        } catch (NoSuchMethodException e) {
            throw new RuntimeException(e);
        }
    }

    static void install(ClassLoader cl, com.joelau.notifyisland.ModuleMain module) throws Exception {
        Class<?> findClass = Refl.cls(cl, "com.vivo.island.view.DynamicCapsuleContainer");
        containerClass = findClass;
        fPagView = Refl.field(findClass, "mPagView");
        fStateController = Refl.field(findClass, "mStateController");
        fDisplayController = Refl.field(findClass, "mAtomIslandDisplayController");
        fContainerAnimator = Refl.field(findClass, "mContainerAnimator");
        Method onDraw = Refl.method(findClass, "onDraw", Canvas.class);
        module.hook(onDraw).intercept(chain -> {
            View view = (View) chain.getThisObject();
            Object result = chain.proceed();
            if (animation != null || startQueued || visibleCapsule(view) == null) {
                return result;
            }
            startQueued = true;
            view.post(() -> startWhenNativeFinishes(view));
            return result;
        });
    }

    static boolean isInstalled() {
        return containerClass != null;
    }

    static void update(View view, boolean active) {
        if (!active) {
            if (fastCharging) reset();
            return;
        }
        Object objectField = null;
        try { objectField = Refl.get(view, fPagView); } catch (Throwable ignored) {}
        if (objectField == null) return;
        if (nativeGlow.get() != objectField) nativeGlow = new WeakReference<>(objectField);
        boolean nativePlaying = isNativePlaying();
        if (nativePlaying) stop();
        if (!fastCharging || nativePlaying) {
            fastCharging = true;
            for (ViewParent parent = view.getParent(); parent != null; parent = parent.getParent()) {
                if (containerClass.isInstance(parent)) {
                    ((View) parent).postInvalidateOnAnimation();
                    return;
                }
            }
        }
    }

    static void reset() {
        fastCharging = false;
        nativeGlow.clear();
        stop();
    }

    static void stop() {
        ValueAnimator valueAnimator = animation;
        if (valueAnimator != null) valueAnimator.cancel();
    }

    private static boolean isNativePlaying() {
        Object obj = nativeGlow.get();
        return obj != null && (Boolean) Refl.invoke(obj, method(obj, "isPlaying"));
    }

    private static void startWhenNativeFinishes(final View view) {
        if (animation == null && visibleCapsule(view) != null) {
            if (isNativePlaying()) {
                view.postDelayed(() -> startWhenNativeFinishes(view), NATIVE_PLAYBACK_CHECK_MS);
                return;
            }
            start(view);
        }
        startQueued = false;
    }

    private static void start(final View view) {
        final GlowOverlay glowOverlay = new GlowOverlay(view);
        glowOverlay.setBounds(0, 0, view.getWidth(), view.getHeight());
        view.getOverlay().add(glowOverlay);
        ValueAnimator ofFloat = ValueAnimator.ofFloat(0f, 1f);
        animation = ofFloat;
        ofFloat.setDuration(PERIOD_MS);
        animation.setRepeatCount(-1);
        animation.setInterpolator(new LinearInterpolator());
        animation.addUpdateListener(valueAnimator -> {
            Object visible = visibleCapsule(view);
            if (visible == null) { valueAnimator.cancel(); return; }
            glowOverlay.outline.set((Path) Refl.invoke(visible, method(visible, "getBoundsPath")));
            glowOverlay.phase = (Float) valueAnimator.getAnimatedValue();
            glowOverlay.setBounds(0, 0, view.getWidth(), view.getHeight());
            glowOverlay.invalidateSelf();
        });
        animation.addListener(new AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(Animator animator) {
                view.getOverlay().remove(glowOverlay);
                animation = null;
            }
        });
        animation.start();
    }

    private static Object visibleCapsule(View view) {
        if (!fastCharging || !ChargingIsland.canAnimateGlow() || !ValueAnimator.areAnimatorsEnabled()
                || !view.isAttachedToWindow() || !view.isShown() || view.getWindowVisibility() != 0
                || view.getWidth() == 0 || view.getHeight() == 0) {
            return null;
        }
        Object stateController = Refl.get(view, fStateController);
        int state = stateController == null ? 0 : (Integer) Refl.invoke(stateController, method(stateController, "getState"));
        if (state != 2 && state != 3) return null;
        Object displayController = Refl.get(view, fDisplayController);
        Object mainIsland = displayController == null ? null : Refl.invoke(displayController, method(displayController, "getMainIsland"));
        if (mainIsland == null || !"battery_charging".equals(Refl.invoke(mainIsland, method(mainIsland, "getId")))) return null;
        Object animator = Refl.get(view, fContainerAnimator);
        Object mainCapsule = getMainCapsule(animator);
        float fraction = (Float) Refl.invoke(mainCapsule, method(mainCapsule, "getExpandFraction"));
        return fraction <= 0.04f ? mainCapsule : null;
    }

    private static Object getMainCapsule(Object animator) {
        try {
            Field f = animator.getClass().getDeclaredField("mMainCapsule");
            f.setAccessible(true);
            return Refl.get(animator, f);
        } catch (NoSuchFieldException e) {
            throw new RuntimeException(e);
        }
    }

    private static void draw(View view, Canvas canvas, Path path, float f) {
        RectF rectF = BOUNDS;
        path.computeBounds(rectF, true);
        float height = rectF.height();
        if (height <= 0 || rectF.width() <= height) return;
        float inset = height * BOLT_INSET_HEIGHT_RATIO;
        float centerX = view.getLayoutDirection() == 1 ? rectF.left + inset : rectF.right - inset;
        float centerY = rectF.centerY();
        float phase = f <= HALO_PEAK_PHASE ? f / HALO_PEAK_PHASE : (1f - f) / BOLT_INSET_HEIGHT_RATIO;
        float cos = (float) ((1 - Math.cos(phase * Math.PI)) * 0.5);
        float max = Math.max(0f, (f - HALO_PEAK_PHASE) / BOLT_INSET_HEIGHT_RATIO);
        float min = Math.min(1f, max / 0.11f) * (float) Math.pow(1 - max, 1.6);
        int save = canvas.save();
        canvas.clipPath(path);
        drawLight(canvas, WAVE, centerX, centerY, height * (max * 3.8f + 0.27f), min);
        drawLight(canvas, HALO, centerX, centerY, height * (0.16f * cos + 0.48f), cos * 0.77f);
        canvas.restoreToCount(save);
    }

    private static void drawLight(Canvas canvas, RadialGradient gradient, float x, float y, float radius, float alpha) {
        if (alpha <= 0) return;
        Matrix matrix = MATRIX;
        matrix.setScale(radius, radius);
        matrix.postTranslate(x, y);
        gradient.setLocalMatrix(matrix);
        Paint paint = PAINT;
        paint.setShader(gradient);
        paint.setAlpha(Math.round(alpha * 255));
        canvas.drawCircle(x, y, radius, paint);
    }

    static final class GlowOverlay extends Drawable {
        private final View host;
        private final Path outline = new Path();
        private float phase;

        @Override public int getOpacity() { return -3; }
        @Override public void setAlpha(int i) {}
        @Override public void setColorFilter(ColorFilter colorFilter) {}

        GlowOverlay(View host) { this.host = host; }

        @Override public void draw(Canvas canvas) {
            ChargingIslandGlow.draw(host, canvas, outline, phase);
        }
    }
}
