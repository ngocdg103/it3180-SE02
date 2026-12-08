package com.bluemoon.services;

import com.bluemoon.dao.ResidenceDAO;
import com.bluemoon.models.*;
import java.time.*;
import java.util.*;

/** US-004 Service for the agreed UI boundary. Correction/new-person APIs remain gated in draft. */
public final class ResidenceServiceImpl implements ResidenceService {
    private final ResidenceDAO dao;
    private final AuthorizationService auth;
    private final Clock clock;
    public ResidenceServiceImpl(ResidenceDAO dao,AuthorizationService auth,Clock clock){this.dao=Objects.requireNonNull(dao);this.auth=Objects.requireNonNull(auth);this.clock=Objects.requireNonNull(clock);}
    @Override public ResidentResult<ResidenceHistory> history(long id){
        auth.requirePermission(Permission.RESIDENT_PROFILE_VIEW);
        try{return dao.history(id);}catch(java.sql.SQLException failure){return error();}
    }
    @Override public ResidentResult<ResidenceChange> record(ResidenceChangeForm form){
        auth.requirePermission(Permission.RESIDENT_PROFILE_UPDATE);
        if(form==null||form.maNhanKhau()<=0||form.loaiSuKien()==null)return invalid("loai_su_kien","Vui lòng chọn nhân khẩu và sự kiện.");
        LocalDate day;
        try{day=LocalDate.parse(Objects.toString(form.ngayHieuLuc(),""));}catch(RuntimeException failure){return invalid("ngay_hieu_luc","Ngày hiệu lực không hợp lệ.");}
        if(day.isAfter(LocalDate.now(clock.withZone(ResidenceDAO.ZONE))))return invalid("ngay_hieu_luc","Ngày hiệu lực không được sau hôm nay.");
        if(form.ghiChu()!=null&&form.ghiChu().length()>500)return invalid("ghi_chu","Lý do tối đa 500 ký tự.");
        if(form.loaiSuKien()==ResidenceEventType.DINH_CHINH||form.correctsEventId()!=null)return invalid("dinh_chinh","Đính chính chờ DTO bổ sung AC10 được xác nhận; chưa ghi dữ liệu.");
        if(form.loaiSuKien()==ResidenceEventType.BASELINE)return invalid("loai_su_kien","BASELINE chỉ qua thao tác xác nhận BQT.");
        try{return dao.record(form,day,clock.instant());}catch(java.sql.SQLException failure){return error();}
    }
    /** Controlled migration operation, not a user-entered residence event. Never invents past history. */
    public ResidentResult<ResidenceChange> confirmBaseline(long id,ResidenceStatus confirmedStatus){
        auth.requirePermission(Permission.RESIDENT_PROFILE_UPDATE);
        if(confirmedStatus==null)return invalid("loai_su_kien","BQT phải xác nhận trạng thái.");
        if(confirmedStatus==ResidenceStatus.TAM_VANG)return invalid("loai_su_kien","BASELINE tạm vắng cần BQT xác nhận thêm trạng thái cư trú trước đó; chờ DTO bổ sung.");
        try{return dao.confirmBaseline(id,confirmedStatus,clock.instant());}catch(java.sql.SQLException failure){return error();}
    }
    private static <T>ResidentResult<T> invalid(String key,String text){return ResidentResult.failure(ResidentResult.Status.VALIDATION_ERROR,text,Map.of(key,text));}
    private static <T>ResidentResult<T> error(){return ResidentResult.failure(ResidentResult.Status.SYSTEM_ERROR,"Không xử lý được biến động cư trú. Vui lòng thử lại.",Map.of());}
}
