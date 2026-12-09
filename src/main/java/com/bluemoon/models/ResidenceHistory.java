package com.bluemoon.models;

import java.util.List;
import java.util.Objects;

/** Current status plus the full history of one resident, newest event first. */
public record ResidenceHistory(Resident resident, ResidenceStatus trangThaiHienTai, List<ResidenceChange> events) {
    public ResidenceHistory {
        Objects.requireNonNull(resident);
        Objects.requireNonNull(trangThaiHienTai);
        events = List.copyOf(events);
    }
}
