package com.joelau.notifyisland.charging;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;

/**
 * Plugin (island) process assembly for the charging island: installs the compact-pill hooks,
 * observes battery state, and keeps the pinned flag in sync with the remote switch.
 */
public final class ChargingPlugin {
    private final com.joelau.notifyisland.ModuleMain module;
    private final SharedPreferences prefs;
    private final ClassLoader loader;
    private final Handler main = new Handler(Looper.getMainLooper());
    private boolean attached;

    public ChargingPlugin(com.joelau.notifyisland.ModuleMain module, SharedPreferences prefs, ClassLoader loader) {
        this.module = module;
        this.prefs = prefs;
        this.loader = loader;
    }

    public void install() {
        try { ChargingIsland.install(loader, module); }
        catch (Throwable t) { com.joelau.notifyisland.ModuleMain.logCharging("charging island hooks unavailable: " + t); }
        try { ChargingIslandCard.install(loader, module); }
        catch (Throwable t) { com.joelau.notifyisland.ModuleMain.logCharging("charging card hooks unavailable: " + t); }
        prefs.registerOnSharedPreferenceChangeListener((changed, key) -> {
            if (ChargingPrefs.KEY_CHARGING_PINNED.equals(key)) applySwitch();
        });
    }

    public void attach(Context context) {
        if (attached) return;
        attached = true;
        ChargingIsland.observeBattery(context.getApplicationContext(), main);
        applySwitch();
    }

    private void applySwitch() {
        main.post(() -> ChargingIsland.setPinned(prefs.getBoolean(ChargingPrefs.KEY_CHARGING_PINNED, false)));
    }
}
