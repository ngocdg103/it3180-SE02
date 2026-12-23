package com.bluemoon.models;

/** US-023 closed synthetic provider catalog (U-Q2). No aliases or lowercase coercion. */
public enum UtilityProvider {
    PWR_DEMO("Điện (PWR_DEMO)"),
    WATER_DEMO("Nước (WATER_DEMO)"),
    NET_DEMO("Internet (NET_DEMO)");

    private final String label;
    UtilityProvider(String label) { this.label = label; }
    public String label() { return label; }
    @Override public String toString() { return label; }
}
