package com.bluemoon.models;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Objects;

/**
 * One append-only US-004 history row. maHoNguon/maHoDich, correctsEventId and ghiChu may be null.
 * recordedBy is the session username written by the Service, never a UI value.
 */
public record ResidenceChange(long id, long maNhanKhau, ResidenceEventType loaiSuKien, LocalDate ngayHieuLuc,
                              ResidenceStatus trangThaiTruoc, ResidenceStatus trangThaiSau,
                              String maHoNguon, String maHoDich, Long correctsEventId, String ghiChu,
                              Instant recordedAt, String recordedBy) {
    public ResidenceChange {
        Objects.requireNonNull(loaiSuKien);
        Objects.requireNonNull(ngayHieuLuc);
        Objects.requireNonNull(trangThaiSau);
        Objects.requireNonNull(recordedAt);
    }
}
