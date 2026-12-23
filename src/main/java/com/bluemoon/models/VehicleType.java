package com.bluemoon.models;

/** US-022 vehicle classification. */
public enum VehicleType {
    MOTO("Xe máy"),
    CAR("Ô tô");

    private final String label;
    VehicleType(String label) { this.label = label; }
    public String label() { return label; }
    @Override public String toString() { return label; }
}
