package com.bluemoon.models;

/**
 * US-004 request, raw UI input (the Service validates and owns every rule). Dates are ISO yyyy-MM-dd text like
 * ResidentForm. Optional fields are null when not used:
 * maHoDich (CHUYEN_HO, CHUYEN_DEN), trangThaiMoi (CHUYEN_DEN: THUONG_TRU or TAM_TRU),
 * maChuHoMoi (head leaves a household that keeps members), correctsEventId (DINH_CHINH).
 * expectedVersions optionally pins the leaving/replacement resident snapshots read by the UI.
 * fieldErrors also include eligibility, baseline and version; any refusal saves nothing.
 * Other keys: loai_su_kien, ngay_hieu_luc, ma_ho_dich, trang_thai_moi, ma_chu_ho_moi, dinh_chinh, ghi_chu.
 */
public record ResidenceChangeForm(long maNhanKhau, ResidenceEventType loaiSuKien, String ngayHieuLuc,
                                  String maHoDich, ResidenceStatus trangThaiMoi, Long maChuHoMoi,
                                  Long correctsEventId, String ghiChu, java.util.Map<Long,Long> expectedVersions) {
    public ResidenceChangeForm {
        expectedVersions=expectedVersions==null?java.util.Map.of():java.util.Map.copyOf(expectedVersions);
    }
    /** Existing callers remain compatible; new UI callers can pin leaving/replacement versions. */
    public ResidenceChangeForm(long id,ResidenceEventType type,String date,String target,ResidenceStatus status,
                               Long head,Long correction,String note) {
        this(id,type,date,target,status,head,correction,note,java.util.Map.of());
    }
}
