package com.bluemoon.models;

/**
 * US-004 request, raw UI input (the Service validates and owns every rule). Dates are ISO yyyy-MM-dd text like
 * ResidentForm. Optional fields are null when not used:
 * maHoDich (CHUYEN_HO, CHUYEN_DEN), trangThaiMoi (CHUYEN_DEN: THUONG_TRU or TAM_TRU),
 * maChuHoMoi (head leaves a household that keeps members), correctsEventId (DINH_CHINH).
 * fieldErrors keys: loai_su_kien, ngay_hieu_luc, ma_ho_dich, trang_thai_moi, ma_chu_ho_moi, dinh_chinh, ghi_chu.
 */
public record ResidenceChangeForm(long maNhanKhau, ResidenceEventType loaiSuKien, String ngayHieuLuc,
                                  String maHoDich, ResidenceStatus trangThaiMoi, Long maChuHoMoi,
                                  Long correctsEventId, String ghiChu) { }
