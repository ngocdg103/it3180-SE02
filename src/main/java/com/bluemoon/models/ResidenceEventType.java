package com.bluemoon.models;

/**
 * US-004 events. SINH / CHUYEN_DEN of a new person / TAM_TRU registration create a resident (US-002 flow) and
 * appear in history; DINH_CHINH corrects an earlier event without editing or deleting it (AC08).
 */
public enum ResidenceEventType {
    CHUYEN_DEN("Chuyển đến"), CHUYEN_DI("Chuyển đi"), SINH("Sinh"), MAT("Mất"),
    TAM_TRU("Tạm trú"), TAM_VANG("Tạm vắng"), TRO_LAI("Trở lại"), CHUYEN_HO("Chuyển hộ nội bộ"),
    DINH_CHINH("Đính chính"), BASELINE("Mốc xác nhận BQT");

    private final String label;

    ResidenceEventType(String label) { this.label = label; }

    public String label() { return label; }

    /** Needs a target household (ma_ho_dich). */
    public boolean needsTargetHousehold() { return this == CHUYEN_HO || this == CHUYEN_DEN; }

    /** A head leaving with this event needs a replacement head while the source household keeps members (AC02). */
    public boolean headLeaves() { return this == CHUYEN_DI || this == CHUYEN_HO || this == MAT; }

    @Override public String toString() { return label; }
}
