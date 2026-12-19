package com.joelau.notifyisland.charging;

import android.app.Application;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.UserManager;
import android.util.Log;
import java.lang.reflect.Method;
import java.util.HashSet;
import java.util.Set;

/** Battery / plug state observer living in SystemUI; pushes the native charge label to the status bar. */
final class ChargingPowerObserver extends BroadcastReceiver {
    private static final IntentFilter BATTERY = new IntentFilter(android.content.Intent.ACTION_BATTERY_CHANGED);
    private static final String TAG = "NyaBlurChargePower";
    private static ChargingPowerObserver instance;

    private final Context context;
    private final Handler worker;
    private final SharedPreferences prefs;
    private Bundle chargeMode;
    private int lastLevel;
    private int lastPlugged;
    private int lastStatus;
    private final Runnable recheck;
    private final Set<Class<?>> bridgeInstalled = new HashSet<>();

    private ChargingPowerObserver(Context context, Handler handler, SharedPreferences prefs) {
        this.lastPlugged = -1;
        this.lastStatus = -1;
        this.context = context;
        this.worker = handler;
        this.prefs = prefs;
        this.recheck = () -> reconcile(context, "recheck", true);
    }

    boolean bridgeInstalledFor(Class<?> cls) { return bridgeInstalled.contains(cls); }
    void markBridgeInstalled(Class<?> cls) { bridgeInstalled.add(cls); }
    boolean chargingSwitchOn() { return prefs.getBoolean(ChargingPrefs.KEY_CHARGING_PINNED, false); }

    static void install(ClassLoader cl, com.joelau.notifyisland.ModuleMain module, SharedPreferences prefs) throws Exception {
        Method attach = Refl.method(Application.class, "attach", Context.class);
        module.hook(attach).intercept(chain -> {
            Object result = chain.proceed();
            Context context = (Context) chain.getThisObject();
            if ("com.android.systemui".equals(context.getPackageName())) {
                HandlerThread thread = new HandlerThread(TAG);
                thread.start();
                Handler handler = new Handler(thread.getLooper());
                IntentFilter filter = new IntentFilter(android.content.Intent.ACTION_BATTERY_CHANGED);
                filter.addAction(android.content.Intent.ACTION_POWER_CONNECTED);
                filter.addAction(android.content.Intent.ACTION_POWER_DISCONNECTED);
                filter.addAction(android.content.Intent.ACTION_SCREEN_ON);
                filter.addAction(android.content.Intent.ACTION_USER_UNLOCKED);
                instance = new ChargingPowerObserver(context, handler, prefs);
                context.registerReceiver(instance, filter, null, handler);
                try { ChargingStateBridge.install(cl, module, instance); }
                catch (Throwable t) { com.joelau.notifyisland.ModuleMain.logCharging("native charging state unavailable: " + t); }
            }
            return result;
        });
    }

    static void updateChargeMode(final String label, final boolean fast) {
        // Publish the platform charging label result even when the charging island is not pinned.
        // The status-bar battery renderer reads this through StatusCollector.
        FastChargeState.fast = label != null && fast;
        final ChargingPowerObserver observer = instance;
        if (observer == null) return;
        observer.worker.post(() -> {
            Bundle mode = observer.chargeMode;
            if (label == null) { observer.chargeMode = null; return; }
            if (mode != null && label.equals(mode.getString("label")) && fast == mode.getBoolean("fast")) return;
            Bundle next = new Bundle();
            next.putString("label", label);
            next.putBoolean("fast", fast);
            observer.chargeMode = next;
            ChargingStatusBar.onChargeModeChanged();
            Log.d(TAG, "native charging label=" + label + " fast=" + fast);
            if (observer.reconcile(observer.context, "native mode", true)) return;
            observer.worker.removeCallbacks(observer.recheck);
            observer.worker.postDelayed(observer.recheck, 750L);
        });
    }

    @Override public void onReceive(Context context, Intent intent) {
        boolean connected = android.content.Intent.ACTION_POWER_CONNECTED.equals(intent.getAction())
                || android.content.Intent.ACTION_POWER_DISCONNECTED.equals(intent.getAction());
        boolean reconciled = reconcile(context, intent.getAction(), !android.content.Intent.ACTION_BATTERY_CHANGED.equals(intent.getAction()));
        if (connected || !reconciled) {
            worker.removeCallbacks(recheck);
            worker.postDelayed(recheck, 750L);
        }
    }

    private boolean reconcile(Context context, String reason, boolean force) {
        if (!((UserManager) context.getSystemService(Context.USER_SERVICE)).isUserUnlocked()) return true;
        Intent sticky = context.registerReceiver(null, BATTERY);
        if (sticky == null) return false;
        int plugged = sticky.getIntExtra("plugged", 0);
        int status = sticky.getIntExtra("status", 1);
        int level = ChargingDetails.isCharging(sticky) ? ChargingDetails.batteryLevel(sticky) : -1;
        if (!force && plugged == lastPlugged && status == lastStatus && level == lastLevel) return true;
        lastPlugged = plugged;
        lastStatus = status;
        lastLevel = level;
        Log.d(TAG, reason + " plugged=" + plugged + " status=" + status + " level=" + level);
        return true;
    }
}
