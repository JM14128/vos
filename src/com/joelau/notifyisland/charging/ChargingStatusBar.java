package com.joelau.notifyisland.charging;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewTreeObserver;
import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.WeakHashMap;

/** Shifts the status icon row clear of the pinned charging capsule on the island. */
final class ChargingStatusBar {
    private static final String AVOID_OFFSET = "mAvoidTranslationX";
    private static final String BATTERY_WIDTH = "mBatteryWidth";
    private static final long ENTER_DURATION_MS = 175;
    private static final String ICON_SPACING = "mIconSpacing";
    private static final float ISLAND_CLEARANCE_DP = 1.0f;
    private static final String ISLAND_SAFETY_MARGIN = "mIslandSafetyMargin";
    private static final float SPACING_REDUCTION_DP = 2.0f;

    private static boolean enabled;
    private static boolean observing;
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static WeakReference<View> activeIcons = new WeakReference<>(null);
    private static final WeakHashMap<View, PerViewState> STATES = new WeakHashMap<>();
    private static final Runnable REFRESH = () -> {
        View view = activeIcons.get();
        if (view != null) view.requestLayout();
    };

    private ChargingStatusBar() {}

    static void onChargeModeChanged() {
        MAIN.removeCallbacks(REFRESH);
        MAIN.post(REFRESH);
        MAIN.postDelayed(REFRESH, 450L);
        MAIN.postDelayed(REFRESH, 4200L);
    }

    static void install(ClassLoader cl, com.joelau.notifyisland.ModuleMain module, SharedPreferences prefs) throws Exception {
        Class<?> container = Refl.cls(cl, "com.android.systemui.statusbar.phone.StatusIconContainer");
        Field fTop = Refl.field(container, "mIsTopStatusBar");
        Field fPolicy = Refl.field(container, "mStatusIslandPolicy");
        Field fTrigger = Refl.field(container, "mTriggerId");
        Field fCurState = Refl.field(container, "mIslandCurState");
        Field fAtomWidth = Refl.field(container, "mAtomIslandWidth");
        Field fBatteryWidth = Refl.field(container, "mBatteryWidth");
        Field fAvoid = Refl.field(container, "mAvoidTranslationX");
        Field fMargin = Refl.field(container, "mIslandSafetyMargin");
        Field fSpacing = Refl.field(container, "mIconSpacing");
        Field fEndSide = Refl.field(container, "mEndSideContent");
        Field fBatteryMeter = Refl.field(container, "mBatteryMeterView");
        Field fCutout = Refl.field(container, "mCenterCutoutWidth");

        installHook(container, module, prefs, fTop, fPolicy, fTrigger, fCurState, fAtomWidth,
                fBatteryWidth, fAvoid, fMargin, fSpacing, fEndSide, fBatteryMeter, fCutout);
    }

    private static void installHook(Class<?> container, com.joelau.notifyisland.ModuleMain module, SharedPreferences prefs,
            Field fTop, Field fPolicy, Field fTrigger, Field fCurState, Field fAtomWidth,
            Field fBatteryWidth, Field fAvoid, Field fMargin, Field fSpacing,
            Field fEndSide, Field fBatteryMeter, Field fCutout) throws Exception {
        Method onLayout = null;
        for (java.lang.reflect.Method m : container.getDeclaredMethods()) {
            if (m.getName().equals("onLayout")) { onLayout = m; m.setAccessible(true); break; }
        }
        Method calculate = Refl.method(container, "calculateIconTranslations");

        for (Method m : new Method[]{onLayout, calculate}) {
            if (m == null) continue;
            module.hook(m).intercept(chain -> {
                View view = (View) chain.getThisObject();
                PerViewState state = stateOf(view);
                Object policy = Refl.get(view, fPolicy);
                if (Refl.getBool(view, fTop) && !state.adjusting && policy != null && view.getParent() instanceof View) {
                    observeSetting(view.getContext(), prefs);
                    activeIcons = new WeakReference<>(view);
                    Object endSide = Refl.get(policy, fEndSide);
                    if (endSide == null || ((View) endSide).getWidth() <= 0) endSide = view.getParent();
                    state.position.edge = (View) endSide;
                    state.position.anchored = false;
                    String trigger = (String) Refl.get(view, fTrigger);
                    int curState = Refl.getInt(view, fCurState);
                    float atomWidth = Refl.getFloat(view, fAtomWidth);
                    if (enabled && "battery_charging".equals(trigger)) {
                        if ((curState == 2 || curState == 3) && Float.isFinite(atomWidth) && atomWidth > 0f
                                && view.getResources().getConfiguration().orientation == 1
                                && Refl.get(policy, fBatteryMeter) != null) {
                            View root = view.getRootView();
                            if (view.getWidth() == 0 || root.getWidth() == 0) return chain.proceed();
                            int[] loc = new int[2];
                            int direction = view.getLayoutDirection() == 1 ? -1 : 1;
                            root.getLocationOnScreen(loc);
                            int rootX = loc[0];
                            state.position.anchored = true;
                            View edge = (View) endSide;
                            int startInLayout = startInLayout(edge, rootX, root.getWidth(), direction, loc);
                            startInLayout = (startInLayout + edge.getWidth() - edge.getPaddingEnd() - view.getWidth())
                                    - ((root.getWidth() + Refl.getInt(policy, fCutout)) / (int) SPACING_REDUCTION_DP);
                            state.oldBatteryWidth = Refl.getFloat(view, fBatteryWidth);
                            state.oldAvoid = Refl.getFloat(view, fAvoid);
                            state.oldMargin = Refl.getFloat(view, fMargin);
                            state.oldSpacing = Refl.getInt(view, fSpacing);
                            float density = view.getResources().getDisplayMetrics().density;
                            Refl.setFloat(view, fBatteryWidth, startInLayout);
                            Refl.setFloat(view, fAvoid, 0f);
                            Refl.setFloat(view, fMargin, Math.min(state.oldMargin, ISLAND_CLEARANCE_DP * density));
                            Refl.setInt(view, fSpacing, Math.max(0, state.oldSpacing - Math.round(density * SPACING_REDUCTION_DP)));
                            state.adjusting = true;
                        }
                    }
                }
                Object result = chain.proceed();
                if (!state.adjusting) return result;
                state.adjusting = false;
                Refl.setFloat(view, fBatteryWidth, state.oldBatteryWidth);
                Refl.setFloat(view, fAvoid, state.oldAvoid);
                Refl.setFloat(view, fMargin, state.oldMargin);
                Refl.setInt(view, fSpacing, state.oldSpacing);
                return result;
            });
        }
    }

    private static PerViewState stateOf(View view) {
        PerViewState state = STATES.get(view);
        if (state == null) {
            state = new PerViewState(view);
            STATES.put(view, state);
        }
        return state;
    }

    private static int startInLayout(View view, int rootX, int rootWidth, int direction, int[] loc) {
        view.getLocationOnScreen(loc);
        int rel = loc[0] - rootX;
        return direction < 0 ? (rootWidth - rel) - view.getWidth() : rel;
    }

    private static void observeSetting(Context context, SharedPreferences prefs) {
        if (observing) return;
        observing = true;
        Context appContext = context.getApplicationContext();
        HandlerThread thread = new HandlerThread("NyaBlurStatusBarSettings");
        thread.start();
        Handler handler = new Handler(thread.getLooper());
        Runnable runnable = () -> {
            if (((android.os.UserManager) appContext.getSystemService(Context.USER_SERVICE)).isUserUnlocked()) {
                try {
                    boolean on = prefs.getBoolean(ChargingPrefs.KEY_CHARGING_PINNED, false);
                    MAIN.post(() -> {
                        enabled = on;
                        View view = activeIcons.get();
                        if (view != null) view.requestLayout();
                    });
                } catch (Throwable t) {
                    com.joelau.notifyisland.ModuleMain.logCharging("read charging island setting failed: " + t);
                }
            }
        };
        appContext.registerReceiver(new BroadcastReceiver() {
            @Override public void onReceive(Context c, Intent i) { runnable.run(); }
        }, new IntentFilter(android.content.Intent.ACTION_USER_UNLOCKED), null, handler);
        prefs.registerOnSharedPreferenceChangeListener((changed, key) -> {
            if (ChargingPrefs.KEY_CHARGING_PINNED.equals(key)) runnable.run();
        });
        handler.post(runnable);
    }

    private static final class PerViewState {
        final IconPosition position;
        boolean adjusting;
        float oldBatteryWidth, oldAvoid, oldMargin;
        int oldSpacing;

        PerViewState(View view) { this.position = new IconPosition(view); }
    }

    private static final class IconPosition implements ViewTreeObserver.OnPreDrawListener, View.OnAttachStateChangeListener {
        private boolean anchored;
        private View edge;
        private float enterOffset;
        private long enteredAt;
        private final View icons;
        private ViewTreeObserver observer;
        private int previousDirection;
        private float stockTranslation;
        private boolean wasAnchored;
        private final int[] location = new int[2];
        private float lastOffset = Float.NaN;
        private float appliedTranslation = Float.NaN;

        IconPosition(View view) {
            this.icons = view;
            view.addOnAttachStateChangeListener(this);
            if (view.isAttachedToWindow()) onViewAttachedToWindow(view);
        }

        @Override public void onViewAttachedToWindow(View view) {
            ViewTreeObserver treeObserver = view.getViewTreeObserver();
            this.observer = treeObserver;
            treeObserver.addOnPreDrawListener(this);
        }

        @Override public void onViewDetachedFromWindow(View view) {
            ViewTreeObserver treeObserver = this.observer;
            if (treeObserver != null && treeObserver.isAlive()) this.observer.removeOnPreDrawListener(this);
            this.observer = null;
            if (view.getTranslationX() == this.appliedTranslation) view.setTranslationX(this.stockTranslation);
            this.appliedTranslation = Float.NaN;
            this.lastOffset = Float.NaN;
            this.wasAnchored = false;
        }

        @Override public boolean onPreDraw() {
            if (this.icons.isAttachedToWindow() && this.icons.getWidth() > 0 && this.edge != null) {
                int direction = this.icons.getLayoutDirection() == 1 ? -1 : 1;
                this.icons.getLocationOnScreen(this.location);
                int width = this.location[0] + (direction > 0 ? this.icons.getWidth() : 0);
                float translationX = this.icons.getTranslationX();
                if (translationX != this.appliedTranslation) this.stockTranslation = translationX;
                this.edge.getLocationOnScreen(this.location);
                float width2 = width - ((this.location[0] + (direction > 0 ? this.edge.getWidth() : 0)) - (this.edge.getPaddingEnd() * direction));
                if (!this.anchored) {
                    if (translationX == this.appliedTranslation) this.icons.setTranslationX(this.stockTranslation);
                    this.lastOffset = (width2 + this.stockTranslation) - translationX;
                    this.wasAnchored = false;
                    this.appliedTranslation = Float.NaN;
                    this.previousDirection = direction;
                    return true;
                }
                long uptime = SystemClock.uptimeMillis();
                if (!this.wasAnchored || this.previousDirection != direction) {
                    this.enterOffset = (this.previousDirection == direction && Float.isFinite(this.lastOffset)) ? this.lastOffset : width2;
                    this.enteredAt = uptime;
                }
                float min = Math.min(ISLAND_CLEARANCE_DP, (uptime - this.enteredAt) / ENTER_DURATION_MS);
                float fade = ISLAND_CLEARANCE_DP - min;
                float offset = this.enterOffset * fade * fade;
                float target = (translationX + offset) - width2;
                this.appliedTranslation = target;
                if (Math.abs(target - translationX) > 0.01f) this.icons.setTranslationX(this.appliedTranslation);
                else this.appliedTranslation = translationX;
                if (min < ISLAND_CLEARANCE_DP) this.icons.postInvalidateOnAnimation();
                this.wasAnchored = true;
                this.previousDirection = direction;
                this.lastOffset = offset;
            }
            return true;
        }
    }
}
