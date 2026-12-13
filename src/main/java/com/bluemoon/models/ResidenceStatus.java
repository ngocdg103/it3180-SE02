package com.bluemoon.models;

import java.util.List;

/**
 * US-004 residence status (SPRINT2_RequirementsBaseline, US-004 BR). Proposed shared contract (Dev-3 UI / Dev-2 DAO,
 * Service); allowedEvents() is the BR/AC07 transition table, the Service stays the authority.
 */
public enum ResidenceStatus {
    THUONG_TRU("Thường trú"), TAM_TRU("Tạm trú"), TAM_VANG("Tạm vắng"),
    DA_CHUYEN_DI("Đã chuyển đi"), DA_MAT("Đã mất");

    private final String label;

    ResidenceStatus(String label) { this.label = label; }

    public String label() { return label; }

    /** THUONG_TRU/TAM_TRU and TAM_VANG count as living here; DA_CHUYEN_DI and DA_MAT do not. */
    public List<ResidenceEventType> allowedEvents() {
        switch (this) {
            case THUONG_TRU: case TAM_TRU:
                return List.of(ResidenceEventType.TAM_VANG, ResidenceEventType.CHUYEN_DI, ResidenceEventType.MAT,
                        ResidenceEventType.CHUYEN_HO, ResidenceEventType.DINH_CHINH);
            case TAM_VANG:
                return List.of(ResidenceEventType.TRO_LAI, ResidenceEventType.CHUYEN_DI, ResidenceEventType.MAT,
                        ResidenceEventType.DINH_CHINH);
            case DA_CHUYEN_DI:
                return List.of(ResidenceEventType.CHUYEN_DEN, ResidenceEventType.DINH_CHINH);
            default:
                return List.of(ResidenceEventType.DINH_CHINH);
        }
    }

    @Override public String toString() { return label; }
}
