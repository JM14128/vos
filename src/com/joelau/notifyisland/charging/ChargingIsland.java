package com.joelau.notifyisland.charging;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.text.TextUtils;
import android.util.Log;
import android.view.View;
import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.text.DecimalFormatSymbols;
import java.util.HashMap;
import java.util.Map;

/**
 * Compact charging pill on the native island: keeps the native charging bean pinned, refreshes
 * the percentage text, suppresses timeout/removal while charging, and feeds the glow/expanded card.
 * Ported from the Nya Blur module; the live-activity ContentProvider channel was dropped.
 */
final class ChargingIsland {
    private static final String CHARGE_ANIMATION = "assets://battery_charging.pag";
    private static final float CHARGING_HALF_WIDTH_REDUCTION_DP = 12.0f;
    private static final float CHARGING_TEXT_CLEARANCE_DP = 3.0f;
    private static final float FAST_CHARGING_HALF_WIDTH_REDUCTION_DP = 8.0f;
    private static final String ID = "battery_charging";
    private static final String MODULE_PACKAGE = "com.vos.iosbar";
    /**
     * Lower priority means a bigger island. Messages run at 2, call/music/navigation/pickup at 3,
     * so the pinned charging island has to sit behind all of them to be squeezed into the side
     * slot instead of holding the main slot itself.
     */
    private static final int SQUEEZE_PRIORITY = 9;
    private static final int LEFT_TEMPLATE_ROUND_IMAGE = 4;
    private static final int LEFT_TEMPLATE_TEXT_ONLY = 2;
    private static final int ISLAND_TYPE_COMBINATION = 2;
    private static final int BALL_ICON_PIXELS = 128;

    private static Context batteryContext;
    private static boolean charging;
    private static Object latestBuilder;
    private static long nativeAnimationUntil;
    private static boolean nativeFastChargeIcon;
    private static boolean pinned;
    private static PowerManager power;
    private static boolean presentationErrorLogged;
    private static Object receiver;
    private static Handler settingsWorker;
    private static CharSequence originalRightContent;
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final Runnable REFRESH_LEVEL = ChargingIsland::refreshLevel;
    private static final Runnable REFRESH_STATUS_BAR = ChargingIsland::refreshStatusBar;
    private static int batteryLevel = -1;
    private static WeakReference<View> leftTemplate = new WeakReference<>(null);
    private static WeakReference<View> rightTemplate = new WeakReference<>(null);
    private static WeakReference<View> sideTemplate = new WeakReference<>(null);

    private static Class<?> receiverClass, beanClass, builderClass;
    private static Field fBuilderId, fBuilderRightContent, fBuilderTimeout, fBuilderPlayPAG;
    private static Field fBuilderPriority, fBuilderType, fBuilderLeftTemplate, fBuilderLeftIcon;
    private static Field fInfoMain, fInfoSide;
    private static Method mGetId, mGetLeftContent, mGetRightContent, mSetRightContent, mGetRightTemplate, mSetPlayPAG;
    private static Method mGetRightIcon;
    private static Method mSetLeftTemplate, mSetLeftIcon;
    private static int originalLeftTemplate = LEFT_TEMPLATE_TEXT_ONLY;
    private static Object originalLeftIcon;
    private static Object fastBallIcon, normalBallIcon;
    private static boolean squeezed;
    private static boolean fastLocked;
    private static int reasonDataSource;
    private static Field fReceivers, fDisplayController;
    private static final Map<String, Field> VIEW_FIELDS = new HashMap<>();
    private static Object islandNotifyHelper;
    private static Method mNotifyHelperGetInstance, mNotifyHelperAvoidance;

    private ChargingIsland() {}

    private static Field viewField(Object view, String name) {
        Field cached = VIEW_FIELDS.get(name);
        if (cached != null) return cached;
        Class<?> c = view.getClass();
        while (c != null) {
            try {
                Field f = c.getDeclaredField(name);
                f.setAccessible(true);
                VIEW_FIELDS.put(name, f);
                return f;
            } catch (NoSuchFieldException ignored) { c = c.getSuperclass(); }
        }
        throw new RuntimeException("no field " + name);
    }

    static void install(ClassLoader cl, com.joelau.notifyisland.ModuleMain module) throws Exception {
        receiverClass = Refl.cls(cl, "com.vivo.island.data.AtomIslandsDataReceiver");
        beanClass = Refl.cls(cl, "com.vivo.island.data.AtomIslandsBean");
        builderClass = Refl.cls(cl, "com.vivo.island.data.AtomIslandsBean$Builder");
        Class<?> ambient = Refl.cls(cl, "com.vivo.island.state.IslandAmbientState");
        Field fReasonTimeout = Refl.field(ambient, "REASON_DATA_DELETE_TIME_OUT");
        Field fReasonDataSource = Refl.field(ambient, "REASON_DATA_DELETE_DATA_SOURCE");
        int reasonTimeout = Refl.getInt(null, fReasonTimeout);
        reasonDataSource = Refl.getInt(null, fReasonDataSource);

        fBuilderId = Refl.field(builderClass, "id");
        fBuilderRightContent = Refl.field(builderClass, "rightContent");
        fBuilderTimeout = Refl.field(builderClass, "timeout");
        try { fBuilderPlayPAG = Refl.field(builderClass, "playPAG"); } catch (RuntimeException ignored) { fBuilderPlayPAG = null; }
        try { fBuilderPriority = Refl.field(builderClass, "priority"); } catch (RuntimeException ignored) { fBuilderPriority = null; }
        try { fBuilderType = Refl.field(builderClass, "atomIslandsType"); } catch (RuntimeException ignored) { fBuilderType = null; }
        try { fBuilderLeftTemplate = Refl.field(builderClass, "leftTemplate"); } catch (RuntimeException ignored) { fBuilderLeftTemplate = null; }
        try { fBuilderLeftIcon = Refl.field(builderClass, "leftIcon"); } catch (RuntimeException ignored) { fBuilderLeftIcon = null; }

        mGetId = Refl.method(beanClass, "getId");
        mGetLeftContent = Refl.method(beanClass, "getLeftContent");
        mGetRightContent = Refl.method(beanClass, "getRightContent");
        mSetRightContent = Refl.method(beanClass, "setRightContent", CharSequence.class);
        mGetRightTemplate = Refl.method(beanClass, "getRightTemplate");
        try { mGetRightIcon = Refl.method(beanClass, "getRightIcon"); } catch (RuntimeException ignored) { mGetRightIcon = null; }
        try { mSetPlayPAG = Refl.method(beanClass, "setPlayPAG", boolean.class); } catch (RuntimeException ignored) { mSetPlayPAG = null; }
        mSetLeftTemplate = Refl.method(beanClass, "setLeftTemplate", int.class);
        mSetLeftIcon = Refl.method(beanClass, "setLeftIcon", android.graphics.drawable.Icon.class);

        fReceivers = Refl.field(receiverClass, "mAtomIslandReceivers");
        fDisplayController = Refl.field(receiverClass, "mAtomIslandDisplayController");

        Method notify = Refl.method(receiverClass, "notifyAtomIsland", builderClass);
        module.hook(notify).intercept(chain -> {
            Object builder = chain.getArg(0);
            if (builder == null) return chain.proceed();
            if (ID.equals(Refl.get(builder, fBuilderId))) {
                receiver = chain.getThisObject();
                CharSequence right = (CharSequence) Refl.get(builder, fBuilderRightContent);
                boolean fast;
                if (fBuilderPlayPAG != null) fast = Refl.getBool(builder, fBuilderPlayPAG);
                else fast = right != null && right.toString().indexOf(DecimalFormatSymbols.getInstance().getDecimalSeparator()) >= 0;
                nativeFastChargeIcon = fast;
                FastChargeState.fast = fast;
                latestBuilder = builder;
                squeezeBuilder(builder);
                if (pinned && batteryLevel >= 0 && !TextUtils.isEmpty(right)) {
                    originalRightContent = right;
                    Refl.set(builder, fBuilderRightContent, formatLevel());
                }
                nativeAnimationUntil = SystemClock.uptimeMillis() + Math.max(0L, Refl.getLong(builder, fBuilderTimeout) - System.currentTimeMillis());
                Object result = chain.proceed();
                if (originalRightContent != null) {
                    Refl.set(builder, fBuilderRightContent, originalRightContent);
                    originalRightContent = null;
                }
                if (builder != latestBuilder) return result;
                Object current = currentIsland();
                ChargingIslandCard.refreshCapsuleText(current);
                scheduleRefresh();
                if (pinned && charging) scheduleStatusBarRefresh(nativeAnimationUntil);
                return result;
            }
            return chain.proceed();
        });

        Method sendAnimation = Refl.method(receiverClass, "sendAnimationMessage", beanClass, long.class);
        module.hook(sendAnimation).intercept(chain -> {
            Object bean = chain.getArg(0);
            if (pinned && charging && ID.equals(Refl.invoke(bean, mGetId))) return null;
            return chain.proceed();
        });

        Method delete = Refl.method(receiverClass, "deleteAtomIsland", String.class, int.class);
        module.hook(delete).intercept(chain -> {
            String id = (String) chain.getArg(0);
            int reason = (Integer) chain.getArg(1);
            if (ID.equals(id)) {
                Log.i("NotifyIsland", "[charging] delete reason=" + reason + " charging=" + charging + " pinned=" + pinned);
                if (!charging) {
                    latestBuilder = null;
                    return chain.proceed();
                }
                if ((reason == reasonTimeout || reason == reasonDataSource) && pinned) {
                    scheduleStatusBarRefresh(SystemClock.uptimeMillis());
                    return null;
                }
                latestBuilder = null;
                scheduleRefresh();
            }
            return chain.proceed();
        });

        Method clearData = Refl.method(receiverClass, "clearData");
        module.hook(clearData).intercept(chain -> {
            ChargingIslandGlow.reset();
            receiver = null;
            latestBuilder = null;
            scheduleRefresh();
            return chain.proceed();
        });

        try { ChargingIslandGlow.install(cl, module); } catch (Throwable t) { logPresentationError(t); }
        try { installPresentationHooks(cl, module); } catch (Throwable t) { logPresentationError(t); }
        try { installStatusBarHooks(cl, module); } catch (Throwable t) { logPresentationError(t); }
        try { installChargingWidthHooks(cl, module); } catch (Throwable t) { logPresentationError(t); }
        try { installSqueezeHooks(cl, module); } catch (Throwable t) { logPresentationError(t); }
    }

    /**
     * The native island only squeezes the second-ranked bean into the round side slot. The charging
     * bean is notified with priority 2 by the platform, which outranks notifications, so the module
     * pushes it behind every real-time island and swaps its text-only left side for a bolt icon
     * whenever it lands in that side slot.
     */
    private static void installSqueezeHooks(ClassLoader cl, com.joelau.notifyisland.ModuleMain module) throws Exception {
        Class<?> infoClass = Refl.cls(cl, "com.vivo.island.data.AtomIslandsInfo");
        fInfoMain = Refl.field(infoClass, "mMainIsland");
        fInfoSide = Refl.field(infoClass, "mSideIsland");
        Method updateInfo;
        try {
            updateInfo = Refl.method(infoClass, "updateInfoFromToShowList", java.util.ArrayList.class,
                    Refl.cls(cl, "com.vivo.island.state.IslandAmbientState"));
        } catch (RuntimeException e) {
            updateInfo = Refl.looseMethod(infoClass, "updateInfoFromToShowList", 2);
        }
        module.hook(updateInfo).intercept(chain -> {
            Object result = chain.proceed();
            try { applySqueeze(chain.getThisObject()); } catch (Throwable t) { logPresentationError(t); }
            return result;
        });

        Class<?> sideClass = Refl.cls(cl, "com.vivo.island.template.AtomSideIslandTemplate");
        Method sideUpdate = Refl.method(sideClass, "updateView", beanClass);
        module.hook(sideUpdate).intercept(chain -> {
            Object bean = chain.getArg(0);
            View view = (View) chain.getThisObject();
            boolean mine = pinned && bean != null && ID.equals(Refl.invoke(bean, mGetId));
            if (mine) sideTemplate = new WeakReference<>(view);
            if (mine) {
                // The side template renders text as soon as leftTemplate is 2, and the platform
                // notifies the charging bean that way; switch it to the icon template before the
                // template binds so the round island never falls back to "正在充电". The battery
                // broadcast can land after the island itself, so this must not wait for `charging`.
                try {
                    Refl.invoke(bean, mSetLeftTemplate, LEFT_TEMPLATE_ROUND_IMAGE);
                    boolean fast = isFastChargeBean(bean);
                    Object icon = ballIcon(bean, fast);
                    if (icon != null) Refl.invoke(bean, mSetLeftIcon, icon);
                    Log.i("NotifyIsland", "[squeeze] side bind fast=" + fast + " icon=" + (icon != null));
                } catch (Throwable t) { logPresentationError(t); }
            }
            Object result = chain.proceed();
            if (mine) {
                try {
                    ((View) Refl.get(view, viewField(view, "mTextView"))).setVisibility(View.GONE);
                    ((View) Refl.get(view, viewField(view, "mIconView"))).setVisibility(View.VISIBLE);
                    view.setOnClickListener(v -> ChargingIslandCard.expandFromSide());
                } catch (Throwable t) { logPresentationError(t); }
            }
            return result;
        });
    }

    private static void squeezeBuilder(Object builder) {
        if (!pinned) return;
        try {
            if (fBuilderPriority != null) Refl.setInt(builder, fBuilderPriority, SQUEEZE_PRIORITY);
            if (fBuilderType != null && Refl.getInt(builder, fBuilderType) != ISLAND_TYPE_COMBINATION) {
                Refl.setInt(builder, fBuilderType, ISLAND_TYPE_COMBINATION);
            }
            if (fBuilderLeftTemplate != null) originalLeftTemplate = Refl.getInt(builder, fBuilderLeftTemplate);
            if (fBuilderLeftIcon != null) originalLeftIcon = Refl.get(builder, fBuilderLeftIcon);
            Log.i("NotifyIsland", "[squeeze] builder priority=" + SQUEEZE_PRIORITY + " leftTemplate=" + originalLeftTemplate
                    + " icon=" + (originalLeftIcon == null ? "null" : "set"));
        } catch (Throwable t) { logPresentationError(t); }
    }

    private static void applySqueeze(Object info) {
        if (info == null || !pinned) return;
        Object main = Refl.get(info, fInfoMain);
        Object side = Refl.get(info, fInfoSide);
        if (isChargingBean(side)) {
            boolean fast = isFastChargeBean(side);
            Object icon = ballIcon(side, fast);
            lockPriority(side);
            Refl.invoke(side, mSetLeftTemplate, LEFT_TEMPLATE_ROUND_IMAGE);
            if (icon != null) Refl.invoke(side, mSetLeftIcon, icon);
            if (!squeezed) Log.i("NotifyIsland", "[squeeze] side ball fast=" + fast + " icon=" + (icon != null));
            squeezed = true;
            return;
        }
        if (isChargingBean(main)) {
            lockPriority(main);
            Refl.invoke(main, mSetLeftTemplate, originalLeftTemplate);
            Refl.invoke(main, mSetLeftIcon, originalLeftIcon);
            if (squeezed) Log.i("NotifyIsland", "[squeeze] back to main pill leftTemplate=" + originalLeftTemplate);
            squeezed = false;
        }
    }

    private static boolean isChargingBean(Object bean) {
        return bean != null && ID.equals(Refl.invoke(bean, mGetId));
    }

    /** Re-binds the round island so a ball that was already drawn as text switches to the bolt. */
    private static void rebindSide() {
        View view = sideTemplate.get();
        if (view == null) return;
        try {
            Object bean = Refl.get(view, viewField(view, "mAtomIslandSideBean"));
            if (!isChargingBean(bean)) return;
            Refl.invoke(view, Refl.method(view.getClass(), "updateView", beanClass), bean);
            Log.i("NotifyIsland", "[squeeze] side rebound fast=" + isFastChargeBean(bean));
        } catch (Throwable t) {
            logPresentationError(t);
        }
    }

    /** Keeps an already published charging bean at the bottom of the ranking after the switch flips. */
    private static void lockPriority(Object bean) {
        if (bean == null) return;
        try { Refl.invoke(bean, Refl.method(beanClass, "setPriority", int.class), SQUEEZE_PRIORITY); }
        catch (Throwable t) { logPresentationError(t); }
    }

    private static boolean isFastChargeBean(Object bean) {
        try {
            CharSequence left = null;
            if (batteryContext != null) {
                left = (CharSequence) Refl.invoke(bean, mGetLeftContent);
                if (ChargingDetails.isFastCharge(batteryContext.getResources(), left)) {
                    FastChargeState.fast = true;
                    return true;
                }
            }
            // Slow charging reuses right template 8 with playPAG cleared, so the template number
            // says nothing about the speed; only the fast-charge label and the PAG playback do.
            if (nativeFastChargeIcon) {
                FastChargeState.fast = true;
                return true;
            }
            FastChargeState.fast = false;
            Log.i("NotifyIsland", "[squeeze] slow charge label=" + left + " playPAG=false");
            return false;
        } catch (Throwable t) {
            return nativeFastChargeIcon;
        }
    }

    /**
     * Fast charging keeps the platform's own super-flash bolt artwork; ordinary charging uses the
     * module's crisp green bolt. Both are rasterised once and cached.
     */
    private static Object ballIcon(Object bean, boolean fast) {
        Object cached = fast ? fastBallIcon : normalBallIcon;
        if (cached != null) return cached;
        Context base = batteryContext;
        if (base == null) return null;
        try {
            Context module = base.createPackageContext(MODULE_PACKAGE, 0);
            android.graphics.drawable.Drawable source = module.getDrawable(ChargingDetails.icon(fast));
            if (source == null) return null;
            float intrinsicWidth = Math.max(1, source.getIntrinsicWidth());
            float intrinsicHeight = Math.max(1, source.getIntrinsicHeight());
            // Rasterise well above the slot size so the round island stays crisp on a 3x density.
            int size = BALL_ICON_PIXELS;
            Bitmap square = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
            Canvas canvas = new Canvas(square);
            float scale = Math.min(size / intrinsicWidth, size / intrinsicHeight) * 0.86f;
            int width = Math.max(1, Math.round(intrinsicWidth * scale));
            int height = Math.max(1, Math.round(intrinsicHeight * scale));
            int left = (size - width) / 2;
            int top = (size - height) / 2;
            source.setBounds(left, top, left + width, top + height);
            source.draw(canvas);
            Object icon = android.graphics.drawable.Icon.createWithBitmap(square);
            if (fast) fastBallIcon = icon; else normalBallIcon = icon;
            return icon;
        } catch (Throwable t) {
            logPresentationError(t);
            return null;
        }
    }

    private static void installChargingWidthHooks(ClassLoader cl, com.joelau.notifyisland.ModuleMain module) throws Exception {
        Class<?> leftTemplateClass = Refl.cls(cl, "com.vivo.island.template.AtomMainIslandLeftTemplate");
        Method updateView = Refl.method(leftTemplateClass, "updateView", beanClass);
        module.hook(updateView).intercept(chain -> {
            Object bean = chain.getArg(0);
            Object result = chain.proceed();
            if (bean == null || !ID.equals(Refl.invoke(bean, mGetId))) return result;
            leftTemplate = new WeakReference<>((View) chain.getThisObject());
            return result;
        });

        Method baseMinWidth = Refl.method(Refl.cls(cl, "com.vivo.island.template.AtomIslandBaseLinearLayout"), "updateMinimumWidth");
        Method leftMinWidth = Refl.method(leftTemplateClass, "updateMinimumWidth");
        for (Method m : new Method[]{baseMinWidth, leftMinWidth}) {
            module.hook(m).intercept(chain -> {
                Object result = chain.proceed();
                View view = (View) chain.getThisObject();
                Object bean = Refl.get(view, viewField(view, "mAtomIslandMainBean"));
                if (pinned && charging && bean != null && ID.equals(Refl.invoke(bean, mGetId))) {
                    float reduction = isFastChargeTemplate(bean) ? FAST_CHARGING_HALF_WIDTH_REDUCTION_DP : CHARGING_HALF_WIDTH_REDUCTION_DP;
                    view.setMinimumWidth(Math.max(0, view.getMinimumWidth() - Math.round(reduction * view.getResources().getDisplayMetrics().density)));
                }
                return result;
            });
        }
    }

    private static void installPresentationHooks(ClassLoader cl, com.joelau.notifyisland.ModuleMain module) throws Exception {
        Class<?> rightTemplateClass = Refl.cls(cl, "com.vivo.island.template.AtomMainIslandRightTemplate");
        Method updateView = Refl.method(rightTemplateClass, "updateView", beanClass);
        module.hook(updateView).intercept(chain -> {
            Object bean = chain.getArg(0);
            View view = (View) chain.getThisObject();
            boolean mine = bean != null && ID.equals(Refl.invoke(bean, mGetId));
            if (mine && pinned && charging && isFastChargeTemplate(bean) && canRefresh()) {
                Refl.set(view, viewField(view, "mLastChargingText"), null);
            }
            if (mine && charging) {
                boolean playing = Boolean.TRUE.equals(Refl.invoke(bean, Refl.method(bean.getClass(), "playPAG")));
                if (playing) fastLocked = true;
                if (fastLocked && mSetPlayPAG != null) {
                    Refl.invoke(bean, mSetPlayPAG, true);
                }
            }
            Object result = chain.proceed();
            if (bean != null) diagPag(view, bean);
            if (!mine) return result;
            rightTemplate = new WeakReference<>(view);
            Object pagView = getPagView(view);
            if (fastLocked && pagView != null) {
                boolean still = Boolean.TRUE.equals(Refl.invoke(pagView, Refl.method(pagView.getClass(), "isPlaying")));
                if (!still) {
                    Refl.invoke(pagView, Refl.method(pagView.getClass(), "setProgress", double.class), 1.0d);
                }
            }
            boolean showFast = pinned && charging && ChargingIslandGlow.isInstalled() && isFastChargeTemplate(bean) && hasFastChargeLabel(view, bean);
            if (showFast) showFastChargeIcon(view);
            else if (pinned && charging && canRefresh()) restoreFastChargeIcon(view);
            ChargingIslandGlow.update(view, showFast);
            return result;
        });

        Method updatePadding = Refl.method(rightTemplateClass, "updateSizeAndPadding");
        module.hook(updatePadding).intercept(chain -> {
            Object result = chain.proceed();
            View view = (View) chain.getThisObject();
            Object bean = Refl.get(view, viewField(view, "mAtomIslandMainBean"));
            if (pinned && charging && bean != null && ID.equals(Refl.invoke(bean, mGetId)) && isFastChargeTemplate(bean)) {
                View textView = (View) Refl.get(view, viewField(view, "mChargingTextView"));
                float tx = textView.getTranslationX();
                float clearance = view.getResources().getDisplayMetrics().density * CHARGING_TEXT_CLEARANCE_DP;
                textView.setTranslationX(Math.copySign(Math.max(0f, Math.abs(tx) - clearance), tx));
            }
            return result;
        });
    }

    private static void installStatusBarHooks(ClassLoader cl, com.joelau.notifyisland.ModuleMain module) throws Exception {
        Class<?> listenerClass = Refl.cls(cl, "com.vivo.island.IslandServiceListener");
        Class<?> proxyClass = Refl.cls(cl, "com.vivo.island.IslandServiceListener$Stub$Proxy");
        Class<?> helperClass = Refl.cls(cl, "com.vivo.island.utils.IslandNotifyHelper");
        mNotifyHelperGetInstance = Refl.method(helperClass, "getInstance");
        mNotifyHelperAvoidance = Refl.method(helperClass, "doStatusBarAvoidanceForIsland");
        islandNotifyHelper = Refl.invokeStatic(mNotifyHelperGetInstance);

        Method setListener = Refl.method(helperClass, "setIslandServiceListener", listenerClass);
        module.hook(setListener).intercept(chain -> {
            Object result = chain.proceed();
            if (chain.getArg(0) != null) MAIN.post(ChargingIsland::refreshStatusBar);
            return result;
        });

        Method notifyUnbind = Refl.method(proxyClass, "notifyClientUnbind");
        module.hook(notifyUnbind).intercept(chain -> {
            if (pinned && charging && currentIsland() != null) return null;
            return chain.proceed();
        });
    }

    private static void scheduleStatusBarRefresh(long at) {
        MAIN.removeCallbacks(REFRESH_STATUS_BAR);
        MAIN.postAtTime(REFRESH_STATUS_BAR, at);
    }

    private static void refreshStatusBar() {
        View view;
        if (pinned && charging && isInteractive() && islandNotifyHelper != null && (view = rightTemplate.get()) != null && view.isShown()) {
            try {
                Object current = currentIsland();
                Object helper = Refl.invokeStatic(mNotifyHelperGetInstance);
                Object display = Refl.get(receiver, fDisplayController);
                Method getMain = Refl.method(display.getClass(), "getMainIsland");
                if (current != null && Refl.get(view, viewField(view, "mAtomIslandMainBean")) == current
                        && Refl.invoke(display, getMain) == current) {
                    Refl.invoke(helper, mNotifyHelperAvoidance);
                }
            } catch (Throwable t) { logPresentationError(t); }
        }
    }

    static void observeBattery(Context context, Handler handler) {
        batteryContext = context;
        settingsWorker = handler;
        power = (PowerManager) context.getSystemService(Context.POWER_SERVICE);
        context.registerReceiver(new BroadcastReceiver() {
            @Override public void onReceive(Context context2, Intent intent) {
                if (Intent.ACTION_BATTERY_CHANGED.equals(intent.getAction())) {
                    updateBattery(intent);
                    return;
                }
                if (Intent.ACTION_SCREEN_OFF.equals(intent.getAction())) ChargingIslandGlow.stop();
                scheduleRefresh();
            }
        }, batteryFilter());
        Intent sticky = context.registerReceiver(null, batteryFilter());
        Log.i("NotifyIsland", "[charging] observeBattery registered");
        if (sticky != null) updateBattery(sticky);
    }

    private static IntentFilter batteryFilter() {
        IntentFilter filter = new IntentFilter(Intent.ACTION_BATTERY_CHANGED);
        filter.addAction(Intent.ACTION_SCREEN_ON);
        filter.addAction(Intent.ACTION_SCREEN_OFF);
        return filter;
    }

    private static void updateBattery(Intent intent) {
        boolean isCharging = ChargingDetails.isCharging(intent);
        int level = ChargingDetails.batteryLevel(intent);
        int plugged = intent.getIntExtra("plugged", 0);
        int status = intent.getIntExtra("status", 1);
        Log.i("NotifyIsland", "[charging] updateBattery plugged=" + plugged + " status=" + status
                + " level=" + level + " charging=" + charging + " pinned=" + pinned);
        ChargingIslandCard.updateBattery(level, isCharging);
        if (isCharging == charging && level == batteryLevel) return;
        boolean justPlugged = isCharging && !charging;
        batteryLevel = level;
        charging = isCharging;
        if (justPlugged) MAIN.postDelayed(ChargingIsland::rebindSide, 600L);
        if (!charging) {
            fastLocked = false;
            ChargingIslandGlow.reset();
            latestBuilder = null;
            Object current = currentIsland();
            Log.i("NotifyIsland", "[charging] unplugged: receiver=" + (receiver != null) + " island=" + (current != null));
            if (pinned && receiver != null) {
                try { Refl.invoke(receiver, deleteAtomIslandMethod(), ID, reasonDataSource); } catch (Throwable t) {
                    Log.i("NotifyIsland", "[charging] self delete failed: " + t);
                }
            }
        }
        scheduleRefresh();
    }

    private static Method deleteAtomIslandMethod() {
        try { return Refl.method(receiverClass, "deleteAtomIsland", String.class, int.class); }
        catch (Exception e) { throw new RuntimeException(e); }
    }

    static void setPinned(boolean value) {
        if (pinned == value) return;
        pinned = value;
        if (!value) {
            ChargingIslandGlow.reset();
            ChargingIslandCard.collapse();
        }
        scheduleRefresh();
        if (!value) MAIN.removeCallbacks(REFRESH_STATUS_BAR);
        if (charging) {
            Object current = currentIsland();
            if (current != null) {
                updateChargingWidth(leftTemplate.get(), current);
                updateChargingWidth(rightTemplate.get(), current);
                Refl.invoke(receiver, removeAnimationMessageMethod(), current);
                if (value) {
                    lockPriority(current);
                    rebindSide();
                    scheduleStatusBarRefresh(nativeAnimationUntil);
                    return;
                }
                Refl.invoke(receiver, deleteAtomIslandMethod(), ID);
                return;
            }
            if (!pinned || latestBuilder == null) return;
            long timeout = Refl.getLong(latestBuilder, fBuilderTimeout);
            Refl.invoke(latestBuilder, buildTimeoutMethod(), System.currentTimeMillis() + 4000);
            try { Refl.invoke(receiver, notifyAtomIslandMethod(), latestBuilder); }
            finally { Refl.invoke(latestBuilder, buildTimeoutMethod(), timeout); }
        }
    }

    private static Method removeAnimationMessageMethod() {
        try { return Refl.method(receiverClass, "removeAnimationMessage", beanClass); }
        catch (Exception e) { throw new RuntimeException(e); }
    }

    private static Method buildTimeoutMethod() {
        try { return Refl.method(builderClass, "buildTimeout", long.class); }
        catch (Exception e) { throw new RuntimeException(e); }
    }

    private static Method notifyAtomIslandMethod() {
        try { return Refl.method(receiverClass, "notifyAtomIsland", builderClass); }
        catch (Exception e) { throw new RuntimeException(e); }
    }

    static boolean canExpand() { return pinned && charging; }

    static boolean canAnimateGlow() { return canExpand() && isInteractive(); }

    private static void updateChargingWidth(View view, Object bean) {
        if (view == null || !view.isShown()) return;
        try {
            if (Refl.get(view, viewField(view, "mAtomIslandMainBean")) == bean) {
                Refl.invoke(view, Refl.method(view.getClass(), "updateMinimumWidth"));
            }
        } catch (Throwable t) { logPresentationError(t); }
    }

    private static void scheduleRefresh() {
        MAIN.removeCallbacks(REFRESH_LEVEL);
        if (pinned && charging && latestBuilder != null && isInteractive()) {
            MAIN.postAtTime(REFRESH_LEVEL, nativeAnimationUntil);
        }
    }

    private static boolean canRefresh() {
        return latestBuilder != null && SystemClock.uptimeMillis() >= nativeAnimationUntil;
    }

    private static boolean isFastChargeTemplate(Object bean) {
        return (Integer) Refl.invoke(bean, mGetRightTemplate) == 8;
    }

    private static boolean hasFastChargeLabel(View view, Object bean) {
        return ChargingDetails.isFastCharge(view.getResources(), (CharSequence) Refl.invoke(bean, mGetLeftContent));
    }

    private static boolean isInteractive() {
        return power == null || power.isInteractive();
    }

    private static void refreshLevel() {
        if (pinned && charging && latestBuilder != null && isInteractive()) {
            if (!canRefresh()) { scheduleRefresh(); return; }
            Object current = currentIsland();
            if (current == null) return;
            View view = rightTemplate.get();
            if (view != null && view.isShown()) restoreFastChargeIcon(view);
            if (batteryLevel < 0) return;
            try { updateLevelText(current, view, formatLevel()); }
            catch (Throwable t) { logPresentationError(t); }
        }
    }

    private static String formatLevel() { return ChargingDetails.percentText(batteryLevel); }

    private static void updateLevelText(Object bean, View view, String text) throws Exception {
        if (TextUtils.equals(text, (CharSequence) Refl.invoke(bean, mGetRightContent))) return;
        Refl.invoke(bean, mSetRightContent, text);
        if (view != null && view.isShown() && Refl.get(view, viewField(view, "mAtomIslandMainBean")) == bean) {
            if (isFastChargeTemplate(bean)) {
                Object textView = Refl.get(view, viewField(view, "mChargingTextView"));
                Refl.invoke(textView, Refl.method(textView.getClass(), "setContent", CharSequence.class), text);
                Refl.set(view, viewField(view, "mLastChargingText"), text);
            } else {
                Object switcher = Refl.get(view, viewField(view, "mTextSwitcher"));
                Refl.invoke(switcher, Refl.method(switcher.getClass(), "setContentOnly", CharSequence.class), text);
            }
            Refl.set(view, viewField(view, "mLastRightContent"), text);
        }
    }

    private static void restoreFastChargeIcon(View view) {
        if (nativeFastChargeIcon) showFastChargeIcon(view);
    }

    private static Object getPagView(View view) {
        try {
            return Refl.get(view, viewField(view, "mPagView"));
        } catch (Throwable t) {
            return null;
        }
    }

    private static void diagPag(View view, Object bean) {
        try {
            boolean playPag = (Boolean) Refl.invoke(bean, Refl.method(bean.getClass(), "playPAG"));
            int template = (Integer) Refl.invoke(bean, mGetRightTemplate);
            Object icon = Refl.invoke(bean, Refl.method(bean.getClass(), "getRightIcon"));
            Object left = Refl.invoke(bean, Refl.method(bean.getClass(), "getLeftContent"));
            String id = String.valueOf(Refl.invoke(bean, mGetId));
            Object pag = getPagView(view);
            Object img = null;
            try { img = Refl.get(view, viewField(view, "mImageView")); } catch (Throwable ignored) {}
            String path = "null";
            String playing = "?";
            int vis = -1, imgVis = -1;
            if (pag != null) {
                path = String.valueOf(Refl.invoke(pag, Refl.method(pag.getClass(), "getPath")));
                playing = String.valueOf(Refl.invoke(pag, Refl.method(pag.getClass(), "isPlaying")));
                vis = ((View) pag).getVisibility();
            }
            if (img != null) imgVis = ((View) img).getVisibility();
            Log.i("NotifyIsland", "[pag] id=" + id + " locked=" + fastLocked + " tpl=" + template + " playPAG=" + playPag + " icon=" + icon
                    + " left=" + left + " pag=" + (pag == null ? "null" : pag.getClass().getName())
                    + " imgVis=" + imgVis + " path=" + path + " playing=" + playing + " vis=" + vis);
        } catch (Throwable t) {
            Log.i("NotifyIsland", "[pag] diag failed: " + t);
        }
    }

    private static void showFastChargeIcon(View view) {
        try {
            Object bean = Refl.get(view, viewField(view, "mAtomIslandMainBean"));
            if (bean == null || !ID.equals(Refl.invoke(bean, mGetId)) || !isFastChargeTemplate(bean)) return;
            Object pag = Refl.get(view, viewField(view, "mPagView"));
            if (pag == null || !CHARGE_ANIMATION.equals(Refl.invoke(pag, Refl.method(pag.getClass(), "getPath")))
                    || (Boolean) Refl.invoke(pag, Refl.method(pag.getClass(), "isPlaying"))
                    || (Double) Refl.invoke(pag, Refl.method(pag.getClass(), "getProgress")) >= 0.99d) {
                return;
            }
            Refl.invoke(pag, Refl.method(pag.getClass(), "setProgress", double.class), 1.0d);
        } catch (Throwable t) { logPresentationError(t); }
    }

    private static void logPresentationError(Throwable th) {
        if (presentationErrorLogged) return;
        presentationErrorLogged = true;
        com.joelau.notifyisland.ModuleMain.logCharging("charging island presentation update failed: " + th);
    }

    private static Object currentIsland() {
        Object obj = receiver;
        if (obj == null) return null;
        return ((Map<?, ?>) Refl.get(obj, fReceivers)).get(ID);
    }
}
