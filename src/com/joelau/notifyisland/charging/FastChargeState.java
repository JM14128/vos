package com.joelau.notifyisland.charging;

/** Shared fast-charge result detected from vivo's native charging-island description/PAG. */
public final class FastChargeState {
    public static volatile boolean fast = false;
    private FastChargeState() {}
}
