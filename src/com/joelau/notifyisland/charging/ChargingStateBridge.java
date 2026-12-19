package com.joelau.notifyisland.charging;

import android.content.Context;
import android.os.Bundle;
import android.os.Handler;
import android.text.TextUtils;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.WeakHashMap;

/**
 * Reads the native charging state (label / fast charge) off the SystemUI island policy and feeds
 * it back through {@link ChargingPowerObserver}. The pending native island is submitted after unlock
 * only when the charging switch is on.
 */
final class ChargingStateBridge {
    private final Class<?> dependencyClass;
    private final Class<?> managerClass;
    private Object pendingIsland;
    private boolean wasCharging;
    private final WeakHashMap<Object, Object> chargeInfoByPolicy = new WeakHashMap<>();
    private final ChargingPowerObserver observer;

    private ChargingStateBridge(Class<?> cls, ChargingPowerObserver observer) {
        this.observer = observer;
        this.managerClass = Refl.cls(cls.getClassLoader(), "com.vivo.systemuiplugin.superx.statusbar.power.ChargingIslandManager");
        this.dependencyClass = Refl.cls(cls.getClassLoader(), "com.vivo.systemuiplugin.LocalDependency");
    }

    static void install(ClassLoader cl, com.joelau.notifyisland.ModuleMain module, ChargingPowerObserver observer) throws Exception {
        Class<?> policyClass = Refl.cls(cl, "com.vivo.systemui.statusbar.island.StatusIslandPolicy");
        Method onBattery = methodByName(policyClass, "onBatteryLevelChanged");
        module.hook(onBattery).intercept(chain -> {
            Object policy = chain.getThisObject();
            Object injector = getFieldObject(policy, "mVivoStatusBarIsLandInjector");
            if (injector == null) return chain.proceed();
            Object island = getFieldObject(injector, "mIStatusBarIsland");
            if (island == null) return chain.proceed();
            Class<?> islandClass = island.getClass();
            if (!observer.bridgeInstalledFor(islandClass)) {
                new ChargingStateBridge(islandClass, observer).hook(islandClass, module);
                observer.markBridgeInstalled(islandClass);
            }
            return chain.proceed();
        });
    }

    private void hook(Class<?> cls, com.joelau.notifyisland.ModuleMain module) throws Exception {
        Class<?> chargeInfoClass = Refl.cls(cls.getClassLoader(), "com.vivo.systemuiplugin.superx.statusbar.power.IslandChargeInfo");
        java.lang.reflect.Constructor<?> ctor = chargeInfoClass.getDeclaredConstructor();
        module.hook(ctor).intercept(chain -> {
            Object result = chain.proceed();
            chargeInfoByPolicy.put(currentPolicy.get(), chain.getThisObject());
            return result;
        });

        Method onState = Refl.method(cls, "onBatteryStateChanged", Bundle.class);
        module.hook(onState).intercept(chain -> {
            Object policy = chain.getThisObject();
            currentPolicy.set(policy);
            Object result = chain.proceed();
            Bundle bundle = (Bundle) chain.getArg(0);
            if (bundle != null) {
                onBattery(bundle, chargeInfoByPolicy.get(policy));
            }
            currentPolicy.remove();
            return result;
        });

        Method setKeyguard = Refl.method(cls, "setKeyguardShowing", boolean.class, boolean.class);
        module.hook(setKeyguard).intercept(chain -> {
            Object result = chain.proceed();
            if ((Boolean) chain.getArg(0) || pendingIsland == null) return result;
            Object manager = manager();
            Handler handler = (Handler) Refl.get(manager, Refl.field(manager.getClass(), "mMainHandler"));
            handler.postDelayed(() -> {
                try { showAfterUnlock(manager); }
                catch (Throwable t) { com.joelau.notifyisland.ModuleMain.logCharging("show charging island after unlock failed: " + t); }
            }, 350L);
            return result;
        });
    }

    private static final ThreadLocal<Object> currentPolicy = new ThreadLocal<>();

    private void onBattery(Bundle bundle, Object chargeInfo) {
        if (!bundle.getBoolean("plugged_in") || !bundle.getBoolean("charging") || bundle.getBoolean("charged")) {
            wasCharging = false;
            pendingIsland = null;
            ChargingPowerObserver.updateChargeMode(null, false);
            return;
        }
        if (chargeInfo == null) return;
        Context context = context(manager());
        CharSequence desc = (CharSequence) Refl.get(chargeInfo, Refl.field(chargeInfo.getClass(), "desc"));
        if (!TextUtils.isEmpty(desc)) {
            ChargingPowerObserver.updateChargeMode(desc.toString(), ChargingDetails.isFastCharge(context.getResources(), desc));
        }
        if ((!wasCharging && isLocked(context)) || pendingIsland != null) pendingIsland = chargeInfo;
        wasCharging = true;
    }

    private void showAfterUnlock(Object manager) {
        Context context = context(manager);
        Object pending = pendingIsland;
        if (pending == null || isLocked(context)) return;
        pendingIsland = null;
        android.content.Intent sticky = context.registerReceiver(null,
                new android.content.IntentFilter(android.content.Intent.ACTION_BATTERY_CHANGED));
        if (!ChargingDetails.isCharging(sticky) || !observer.chargingSwitchOn()) return;
        int level = ChargingDetails.batteryLevel(sticky);
        Field fLevel = Refl.field(pending.getClass(), "level");
        if (level >= 0) Refl.setInt(pending, fLevel, level);
        Field fAnim = Refl.field(pending.getClass(), "animationFirst");
        CharSequence desc = (CharSequence) Refl.get(pending, Refl.field(pending.getClass(), "desc"));
        Refl.setBool(pending, fAnim, ChargingDetails.isFastCharge(context.getResources(), desc));
        Refl.setInt(manager, Refl.field(manager.getClass(), "mIslandState"), -1);
        Refl.setBool(manager, Refl.field(manager.getClass(), "mHasCreatedShow"), false);
        Method update = Refl.method(manager.getClass(), "onUpdateIslandInfo", int.class, pending.getClass());
        Refl.invoke(manager, update, 0, pending);
    }

    private Object manager() {
        Object dependency = Refl.staticField(Refl.field(dependencyClass, "sDependency"));
        Method getDependency = Refl.looseMethod(dependency.getClass(), "getDependencyInner", 1);
        return Refl.invoke(dependency, getDependency, managerClass);
    }

    private static Context context(Object obj) {
        return (Context) Refl.get(obj, Refl.field(obj.getClass(), "mContext"));
    }

    private static boolean isLocked(Context context) {
        return ((android.app.KeyguardManager) context.getSystemService(Context.KEYGUARD_SERVICE)).isKeyguardLocked();
    }

    private static Object getFieldObject(Object owner, String name) {
        try {
            Field f = owner.getClass().getDeclaredField(name);
            f.setAccessible(true);
            return Refl.get(owner, f);
        } catch (NoSuchFieldException e) {
            return null;
        }
    }

    private static Method methodByName(Class<?> cls, String name) throws NoSuchMethodException {
        for (Method m : cls.getDeclaredMethods()) {
            if (m.getName().equals(name)) { m.setAccessible(true); return m; }
        }
        throw new NoSuchMethodException(name);
    }
}
