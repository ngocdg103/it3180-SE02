package com.bluemoon.services;

import com.bluemoon.dao.ResidenceDAO;
import com.bluemoon.dao.ResidenceCompletionDAO;
import com.bluemoon.dao.BaselineUnavailableException;
import com.bluemoon.models.*;
import java.time.*;
import java.util.*;

/** US-004 Service through AC18. Production rollout still requires Lead review and QA. */
public final class ResidenceServiceImpl implements ResidenceService {
    private final ResidenceDAO dao;
    private final AuthorizationService auth;
    private final Clock clock;
    private final BaselineEvidenceVerifier evidence;
    public ResidenceServiceImpl(ResidenceDAO dao,AuthorizationService auth,Clock clock){this(dao,auth,clock,BaselineEvidenceVerifier.UNAVAILABLE);}
    public ResidenceServiceImpl(ResidenceDAO dao,AuthorizationService auth,Clock clock,BaselineEvidenceVerifier evidence){this.dao=Objects.requireNonNull(dao);this.auth=Objects.requireNonNull(auth);this.clock=Objects.requireNonNull(clock);this.evidence=Objects.requireNonNull(evidence);}
    @Override public ResidentResult<ResidenceHistory> history(long id){
        auth.requirePermission(Permission.RESIDENT_PROFILE_VIEW);
        try{return dao.history(id);}catch(BaselineUnavailableException failure){return unverified();}catch(java.sql.SQLException|RuntimeException failure){return error();}
    }
    @Override public ResidentResult<ResidenceChange> record(ResidenceChangeForm form){
        auth.requirePermission(Permission.RESIDENT_PROFILE_UPDATE);
        if(form==null||form.maNhanKhau()<=0||form.loaiSuKien()==null)return invalid("loai_su_kien","Vui lòng chọn nhân khẩu và sự kiện.");
        for(var entry:form.expectedVersions().entrySet())if(entry.getValue()<0||
            (entry.getKey()!=form.maNhanKhau()&&!entry.getKey().equals(form.maChuHoMoi())))
            return invalid(ResidenceErrors.VERSION,"Phiên bản nhân khẩu không hợp lệ.");
        LocalDate day;
        try{day=LocalDate.parse(Objects.toString(form.ngayHieuLuc(),""));}catch(RuntimeException failure){return invalid("ngay_hieu_luc","Ngày hiệu lực không hợp lệ.");}
        if(day.isAfter(LocalDate.now(clock.withZone(ResidenceDAO.ZONE))))return invalid("ngay_hieu_luc","Ngày hiệu lực không được sau hôm nay.");
        if(form.ghiChu()!=null&&form.ghiChu().length()>500)return invalid("ghi_chu","Lý do tối đa 500 ký tự.");
        if(form.loaiSuKien()==ResidenceEventType.DINH_CHINH||form.correctsEventId()!=null)return invalid("dinh_chinh","Dùng correct(ResidenceCorrectionForm) cho AC10; record không được ghi đè bản gốc.");
        if(form.loaiSuKien()==ResidenceEventType.BASELINE)return invalid("loai_su_kien","BASELINE chỉ qua thao tác xác nhận BQT.");
        try{return dao.record(form,day,clock.instant());}catch(BaselineUnavailableException failure){return unverified();}catch(AccessDeniedException denied){throw denied;}catch(java.sql.SQLException|RuntimeException failure){return error();}
    }
    @Override public ResidentResult<List<Long>> headCandidates(long leavingResidentId,ResidenceEventType type,String effectiveDate){
        auth.requirePermission(Permission.RESIDENT_PROFILE_UPDATE);
        if(leavingResidentId<=0||type==null||!type.headLeaves())return invalid("loai_su_kien","Vui lòng chọn nhân khẩu và sự kiện cần người thay chủ hộ.");
        var day=date(effectiveDate);
        if(day==null||day.isAfter(today()))return invalid("ngay_hieu_luc","Ngày hiệu lực không hợp lệ.");
        try{return dao.headCandidates(leavingResidentId,type,day);}catch(BaselineUnavailableException failure){return unverified();}catch(AccessDeniedException denied){throw denied;}catch(java.sql.SQLException|RuntimeException failure){return error();}
    }
    /** Controlled migration operation, not a user-entered residence event. Never invents past history. */
    public ResidentResult<ResidenceChange> confirmBaseline(long id,ResidenceStatus confirmedStatus){
        auth.requirePermission(Permission.RESIDENT_PROFILE_UPDATE);
        return invalid("baseline","Cần ResidenceBaselineForm có bằng chứng BQT và prior-status xác minh.");
    }
    @Override public ResidentResult<ResidenceChange> confirmBaseline(ResidenceBaselineForm form){
        auth.requirePermission(Permission.RESIDENT_PROFILE_UPDATE);
        if(form==null||form.residentId()<=0||form.confirmedStatus()==null||blank(form.evidenceReference())||form.evidenceReference().length()>200
            ||form.evidenceSha256()==null||!form.evidenceSha256().matches("[a-fA-F0-9]{64}")||blank(form.verifiedBy())||form.verifiedBy().length()>100)
            return invalid("baseline","Thiếu hoặc sai bằng chứng BQT.");
        var status=form.confirmedStatus();var prior=form.priorPresentStatus();
        if((status==ResidenceStatus.TAM_VANG&&(prior!=ResidenceStatus.THUONG_TRU&&prior!=ResidenceStatus.TAM_TRU))
            ||((status==ResidenceStatus.THUONG_TRU||status==ResidenceStatus.TAM_TRU)&&prior!=status))return invalid("baseline","Thiếu prior-status phù hợp đã xác minh; không suy đoán lịch sử.");
        if(prior!=null&&prior!=ResidenceStatus.THUONG_TRU&&prior!=ResidenceStatus.TAM_TRU)return invalid("baseline","Prior-status phải là trạng thái cư trú đã xác minh.");
        if(form.evidenceKind()!=ResidenceVerificationStatus.VERIFIED_BQT&&form.evidenceKind()!=ResidenceVerificationStatus.SYNTHETIC_TEST_ONLY)return invalid("baseline","Bằng chứng chưa xác minh.");
        if(form.evidenceKind()==ResidenceVerificationStatus.VERIFIED_BQT&&(form.evidenceReference().contains("SYNTHETIC_TEST_ONLY")||form.verifiedBy().contains("SYNTHETIC_TEST_ONLY")))return invalid("baseline","Không được đổi nhãn bằng chứng TEST thành BQT thật.");
        if(form.evidenceKind()==ResidenceVerificationStatus.SYNTHETIC_TEST_ONLY&&(!evidence.allowsSyntheticTestEvidence()||!"SYNTHETIC_TEST_ONLY".equals(form.verifiedBy())||!form.evidenceReference().startsWith("SYNTHETIC_TEST_ONLY")))return invalid("baseline","Bằng chứng giả lập phải gắn SYNTHETIC_TEST_ONLY và dùng verifier TEST riêng.");
        if(!evidence.verifies(form))return invalid("baseline","Bằng chứng không khớp sổ xác minh tin cậy hoặc chưa được cung cấp.");
        try{return new ResidenceCompletionDAO(dao).baseline(form,clock.instant());}catch(BaselineUnavailableException failure){return unverified();}catch(AccessDeniedException denied){throw denied;}catch(java.sql.SQLException|RuntimeException failure){return error();}
    }
    @Override public ResidentResult<ResidenceChange> correct(ResidenceCorrectionForm form){
        auth.requirePermission(Permission.RESIDENT_PROFILE_UPDATE);
        if(form==null||form.correctsEventId()<=0||form.correctedEventType()==null||form.correctedEventType()==ResidenceEventType.BASELINE
            ||form.correctedEventType()==ResidenceEventType.DINH_CHINH)return invalid("dinh_chinh","Chỉ được sửa sự kiện trong allowlist SRS, không sửa BASELINE.");
        LocalDate day=date(form.effectiveDate());if(day==null||day.isAfter(today()))return invalid("ngay_hieu_luc","Ngày hiệu lực không hợp lệ.");
        if(blank(form.sourceHousehold())||blank(form.targetHousehold())||form.sourceHousehold().length()>20||form.targetHousehold().length()>20)return invalid("ma_ho_dich","Thiếu hoặc sai hộ nguồn/đích.");
        if(form.reason()!=null&&form.reason().length()>500)return invalid("ghi_chu","Lý do tối đa 500 ký tự.");
        try{return new ResidenceCompletionDAO(dao).correct(form,day,clock.instant());}catch(BaselineUnavailableException failure){return unverified();}catch(AccessDeniedException denied){throw denied;}catch(java.sql.SQLException|RuntimeException failure){return error();}
    }
    @Override public ResidentResult<ResidenceCorrectionPreview> previewCorrection(ResidenceCorrectionForm form){
        auth.requirePermission(Permission.RESIDENT_PROFILE_UPDATE);
        if(form==null||form.correctsEventId()<=0||form.correctedEventType()==null||form.correctedEventType()==ResidenceEventType.BASELINE
            ||form.correctedEventType()==ResidenceEventType.DINH_CHINH)return invalid("dinh_chinh","Chỉ được sửa sự kiện trong allowlist SRS, không sửa BASELINE.");
        LocalDate day=date(form.effectiveDate());if(day==null||day.isAfter(today()))return invalid("ngay_hieu_luc","Ngày hiệu lực không hợp lệ.");
        if(blank(form.sourceHousehold())||blank(form.targetHousehold())||form.sourceHousehold().length()>20||form.targetHousehold().length()>20)return invalid("ma_ho_dich","Thiếu hoặc sai hộ nguồn/đích.");
        if(form.reason()!=null&&form.reason().length()>500)return invalid("ghi_chu","Lý do tối đa 500 ký tự.");
        try{return new ResidenceCompletionDAO(dao).previewCorrection(form,day,clock.instant());}catch(BaselineUnavailableException failure){return unverified();}catch(AccessDeniedException denied){throw denied;}catch(java.sql.SQLException|RuntimeException failure){return error();}
    }
    @Override public ResidentResult<ResidenceChange> register(ResidenceNewResidentForm form){
        auth.requirePermission(Permission.RESIDENT_PROFILE_UPDATE);auth.requirePermission(Permission.RESIDENT_PROFILE_CREATE);
        if(form==null||form.resident()==null)return invalid("resident","Thiếu thông tin cư dân US-002.");
        String key;try{key=UUID.fromString(Objects.toString(form.requestId(),"")).toString();if(!key.equalsIgnoreCase(form.requestId()))throw new IllegalArgumentException();}catch(RuntimeException failure){return invalid("request_id","Cần mã request UUID hợp lệ và giữ nguyên khi retry.");}
        if(form.eventType()!=ResidenceEventType.SINH&&form.eventType()!=ResidenceEventType.TAM_TRU&&form.eventType()!=ResidenceEventType.CHUYEN_DEN)return invalid("loai_su_kien","Cư dân mới chỉ dùng SINH/TAM_TRU/CHUYEN_DEN.");
        var day=date(form.effectiveDate());if(day==null||day.isAfter(today()))return invalid("ngay_hieu_luc","Ngày hiệu lực không hợp lệ.");
        if(!day.equals(date(form.resident().ngayChuyenDen())))return invalid("ngay_chuyen_den","Ngày đến của hồ sơ mới phải khớp sự kiện đầu tiên.");
        if(blank(form.resident().maHo()))return invalid("ma_ho","Vui lòng chọn hộ.");
        if(form.reason()!=null&&form.reason().length()>500)return invalid("ghi_chu","Lý do tối đa 500 ký tự.");
        var normalized=new ResidenceNewResidentForm(key,form.resident(),form.eventType(),form.effectiveDate(),form.reason());
        try{return new ResidenceCompletionDAO(dao).register(normalized,hash(normalized),clock.instant(),repository ->
            new ResidentServiceImpl(repository,dao.households(),auth,clock.withZone(ResidenceDAO.ZONE)).createForHousehold(form.resident(),null));
        }catch(BaselineUnavailableException failure){return unverified();}catch(AccessDeniedException denied){throw denied;}catch(java.sql.SQLException|RuntimeException failure){return error();}
    }
    private LocalDate today(){return LocalDate.now(clock.withZone(ResidenceDAO.ZONE));}
    @Override public ResidentResult<ResidenceVerification> verification(long id){
        auth.requirePermission(Permission.RESIDENT_PROFILE_VIEW);
        try{return dao.verification(id);}catch(java.sql.SQLException failure){return error();}
    }
    private static <T>ResidentResult<T> unverified(){return invalid("baseline","Thiếu bằng chứng/prior-status hợp lệ hoặc lịch sử trước mốc chưa xác minh.");}
    private static LocalDate date(String s){try{return LocalDate.parse(Objects.toString(s,""));}catch(RuntimeException failure){return null;}}
    private static boolean blank(String s){return s==null||s.isBlank();}
    private static String hash(ResidenceNewResidentForm f){
        try{
            var r=f.resident();var digest=java.security.MessageDigest.getInstance("SHA-256");
            for(Object value:new Object[]{r.maHo(),r.hoTen(),r.ngaySinh(),r.gioiTinh(),r.soCccd(),r.quanHeChuHo(),r.ngayChuyenDen(),f.eventType(),f.effectiveDate(),f.reason()}){
                digest.update((byte)(value==null?0:1));
                var bytes=Objects.toString(value,"<null>").getBytes(java.nio.charset.StandardCharsets.UTF_8);
                digest.update(java.nio.ByteBuffer.allocate(4).putInt(bytes.length).array());digest.update(bytes);
            }return HexFormat.of().formatHex(digest.digest());
        }catch(java.security.NoSuchAlgorithmException impossible){throw new IllegalStateException(impossible);}
    }
    private static <T>ResidentResult<T> invalid(String key,String text){return ResidentResult.failure(ResidentResult.Status.VALIDATION_ERROR,text,Map.of(key,text));}
    private static <T>ResidentResult<T> error(){return ResidentResult.failure(ResidentResult.Status.SYSTEM_ERROR,"Không xử lý được biến động cư trú. Vui lòng thử lại.",Map.of());}
}
