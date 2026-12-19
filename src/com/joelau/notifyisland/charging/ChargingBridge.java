package com.joelau.notifyisland.charging;

import android.content.SharedPreferences;

/** SystemUI process assembly for the charging island: status-icon avoidance and battery observer. */
public final class ChargingBridge {
    private final com.joelau.notifyisland.ModuleMain module;
    private final SharedPreferences prefs;
    private final ClassLoader loader;

    public ChargingBridge(com.joelau.notifyisland.ModuleMain module, SharedPreferences prefs, ClassLoader loader) {
        this.module = module;
        this.prefs = prefs;
        this.loader = loader;
    }

    public void install() {
        try { ChargingStatusBar.install(loader, module, prefs); }
        catch (Throwable t) { com.joelau.notifyisland.ModuleMain.logCharging("charging status bar unavailable: " + t); }
        try { ChargingPowerObserver.install(loader, module, prefs); }
        catch (Throwable t) { com.joelau.notifyisland.ModuleMain.logCharging("charging power observer unavailable: " + t); }
    }
}
