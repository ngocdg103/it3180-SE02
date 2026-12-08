package com.bluemoon.dao;

import com.bluemoon.models.*;
import com.bluemoon.services.*;
import java.sql.*;
import java.time.*;
import java.util.*;
import java.util.function.Function;
import static com.bluemoon.dao.ResidenceDAO.*;

/** Composition for AC10/11/12; all writes use ResidenceDAO's caller-owned transaction. */
public final class ResidenceCompletionDAO {
    private final ResidenceDAO dao;
    public ResidenceCompletionDAO(ResidenceDAO dao){this.dao=Objects.requireNonNull(dao);}

    public ResidentResult<ResidenceChange> baseline(ResidenceBaselineForm f,Instant now)throws SQLException{
        return dao.transaction((c,actor)->{
            if(f.evidenceKind()==ResidenceVerificationStatus.SYNTHETIC_TEST_ONLY&&!ResidenceTimeline.syntheticContext(c))return invalid("baseline","SYNTHETIC_TEST_ONLY chỉ được dùng trong TEST opt-in, không production/demo.");
            var r=dao.resident(c,f.residentId());if(r==null)return missing();
            if(!dao.lockHouseholds(c,List.of(r.maHo())))return missing();
            if(!ResidenceTimeline.load(c,f.residentId(),true).isEmpty())return invalid("baseline","Lịch sử đã tồn tại; không ghi lại BASELINE.");
            var result=dao.append(c,actor,r.maNhanKhau(),ResidenceEventType.BASELINE,now.atZone(ZONE).toLocalDate(),now,null,
                f.confirmedStatus(),f.priorPresentStatus(),r.maHo(),r.maHo(),null,now);
            try(var s=c.prepareStatement("INSERT INTO residence_baseline_evidence(event_id,evidence_reference,evidence_sha256,verified_by,evidence_kind) VALUES(?,?,?,?,?)")){
                s.setLong(1,result.data().orElseThrow().id());s.setString(2,f.evidenceReference());s.setString(3,f.evidenceSha256().toLowerCase(Locale.ROOT));s.setString(4,f.verifiedBy());s.setString(5,f.evidenceKind().name());s.executeUpdate();
            }
            return result;
        });
    }

    public ResidentResult<ResidenceChange> register(ResidenceNewResidentForm f,String hash,Instant now,
            Function<ResidentRepository,ResidentResult<Resident>> create)throws SQLException{
        return dao.transaction((c,actor)->{
            // Same household serialization as US-002; a retry sees the committed request before creating anything.
            if(!dao.lockHouseholds(c,List.of(f.resident().maHo().trim())))return invalid("ma_ho","Không tìm thấy hộ.");
            try(var s=c.prepareStatement("SELECT payload_hash,event_id FROM residence_registration_requests WHERE request_id=? FOR UPDATE")){
                s.setString(1,f.requestId());try(var r=s.executeQuery()){if(r.next()){
                    if(!r.getString(1).equals(hash))return invalid("request_id","Mã request đã dùng cho dữ liệu khác.");
                    return ResidentResult.success("Yêu cầu đã được ghi nhận.",event(c,r.getLong(2)));
                }}
            }
            var created=create.apply(new ResidentDAO(dao.db,dao.audit).inTransaction(c));
            if(!created.isSuccess())return ResidentResult.failure(created.status()==ResidentResult.Status.CONFIRMATION_REQUIRED?ResidentResult.Status.VALIDATION_ERROR:created.status(),created.message(),created.fieldErrors().isEmpty()?Map.of("quan_he_chu_ho",created.message()):created.fieldErrors());
            var r=created.data().orElseThrow();var day=LocalDate.parse(f.effectiveDate());
            var status=f.eventType()==ResidenceEventType.TAM_TRU?ResidenceStatus.TAM_TRU:ResidenceStatus.THUONG_TRU;
            var result=dao.append(c,actor,r.maNhanKhau(),f.eventType(),day,day.atStartOfDay(ZONE).toInstant(),null,status,status,r.maHo(),r.maHo(),f.reason(),now);
            try(var s=c.prepareStatement("INSERT INTO residence_registration_requests VALUES(?,?,?)")){
                s.setString(1,f.requestId());s.setString(2,hash);s.setLong(3,result.data().orElseThrow().id());s.executeUpdate();
            }
            return result;
        });
    }

    private static ResidenceChange event(Connection c,long id)throws SQLException{
        try(var s=c.prepareStatement("SELECT * FROM residence_changes WHERE id=?")){s.setLong(1,id);try(var r=s.executeQuery()){return r.next()?ResidenceDAO.map(r):null;}}
    }

    @FunctionalInterface private interface CorrectionWork<T> {
        ResidentResult<T> run(Connection c,Account actor,ResidenceChange original,List<ResidenceTimeline.State> states,
            Set<String> households,Instant effective)throws SQLException;
    }
    private <T> ResidentResult<T> prepareCorrection(ResidenceCorrectionForm f,LocalDate day,Instant now,CorrectionWork<T> work)throws SQLException {
        return dao.transaction((c,actor)->{
            var original=event(c,f.correctsEventId());
            if(original==null)return missing();
            if(original.loaiSuKien()==ResidenceEventType.BASELINE)return invalid("dinh_chinh","BASELINE không thuộc allowlist đính chính sự kiện cư trú.");
            long id=original.maNhanKhau();var initial=dao.resident(c,id);if(initial==null)return missing();
            if(day.isBefore(initial.ngaySinh()))return invalid("ngay_hieu_luc","Ngày hiệu lực không được trước ngày sinh.");
            var rows=ResidenceTimeline.load(c,id,false);var households=new TreeSet<String>();households.add(initial.maHo());
            households.add(f.sourceHousehold());households.add(f.targetHousehold());
            for(var row:rows){if(row.event().maHoNguon()!=null)households.add(row.event().maHoNguon());households.add(row.event().maHoDich());}
            if(!dao.lockHouseholds(c,households))return invalid("ma_ho_dich","Không tìm thấy hộ trong đính chính.");
            rows=ResidenceTimeline.load(c,id,true);
            // Refuse a stale leaf: corrections form a chain; nothing is overwritten or silently last-write-wins.
            if(rows.stream().anyMatch(r->Objects.equals(r.event().correctsEventId(),f.correctsEventId())))return invalid("dinh_chinh","Sự kiện đã có đính chính mới; hãy tải lại.");
            if(rows.stream().anyMatch(r->!households.contains(r.event().maHoDich()) || (r.event().maHoNguon()!=null&&!households.contains(r.event().maHoNguon()))))return invalid("dinh_chinh","Chuỗi vừa thay đổi; hãy tải lại.");
            var beforeStates=ResidenceTimeline.replay(rows);var prior=beforeStates.get(beforeStates.size()-1);
            var proposed=new ResidenceChange(Long.MAX_VALUE,id,f.correctedEventType(),day,original.trangThaiTruoc(),original.trangThaiSau(),
                f.sourceHousehold(),f.targetHousehold(),original.id(),f.reason(),now,actor.username());
            Instant effective=day.atStartOfDay(ZONE).toInstant();
            if(!rows.isEmpty()&&rows.get(0).event().loaiSuKien()==ResidenceEventType.BASELINE
                &&day.equals(rows.get(0).event().ngayHieuLuc())&&effective.isBefore(rows.get(0).effectiveAt()))effective=rows.get(0).effectiveAt();
            var trial=new ArrayList<>(rows);trial.add(new ResidenceTimeline.Row(proposed,effective,prior.present()));
            List<ResidenceTimeline.State> states;
            try{states=ResidenceTimeline.replay(trial);}catch(ResidenceTimeline.Invalid invalid){return invalid("dinh_chinh",invalid.getMessage());}

            return work.run(c,actor,original,states,households,effective);
        });
    }
    public ResidentResult<ResidenceCorrectionPreview> previewCorrection(ResidenceCorrectionForm f,LocalDate day,Instant now)throws SQLException {
        return prepareCorrection(f,day,now,(c,actor,original,states,households,effective)->{
            var result=ResidenceReconciliation.reconcile(c,dao,original.maNhanKhau(),states,households,f,effective,true);
            if(result.error()!=null)return invalid("reconciliation",result.error());
            return ResidentResult.success("Correction before/after; no changes saved.",result.preview());
        });
    }
    public ResidentResult<ResidenceChange> correct(ResidenceCorrectionForm f,LocalDate day,Instant now)throws SQLException {
        return prepareCorrection(f,day,now,(c,actor,original,states,households,effective)->{
            long id=original.maNhanKhau();
            var corrected=states.stream().filter(v->v.row().event().id()==Long.MAX_VALUE).findFirst().orElseThrow();
            var reconciliation=ResidenceReconciliation.apply(c,dao,id,states,households,f,effective);
            if(reconciliation!=null)return invalid("reconciliation",reconciliation);
            long key;
            try(var s=c.prepareStatement("INSERT INTO residence_changes(ma_nhan_khau,loai_su_kien,ngay_hieu_luc,effective_at,trang_thai_truoc,trang_thai_sau,previous_present_status,ma_ho_nguon,ma_ho_dich,corrects_event_id,ghi_chu,recorded_at,recorded_by) VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?)",Statement.RETURN_GENERATED_KEYS)){
                s.setLong(1,id);s.setString(2,f.correctedEventType().name());s.setObject(3,day);s.setObject(4,LocalDateTime.ofInstant(effective,ZoneOffset.UTC));
                s.setString(5,corrected.before()==null?null:corrected.before().name());s.setString(6,corrected.after().name());s.setString(7,corrected.present().name());
                s.setString(8,f.sourceHousehold());s.setString(9,f.targetHousehold());s.setLong(10,original.id());s.setString(11,f.reason());s.setObject(12,LocalDateTime.ofInstant(now,ZoneOffset.UTC));s.setString(13,actor.username());s.executeUpdate();
                try(var r=s.getGeneratedKeys()){r.next();key=r.getLong(1);}
            }
            var saved=event(c,key);
            dao.audit.record(c,AuditAction.RESIDENCE_CHANGE,Long.toString(id),auditFields(original),auditFields(saved));
            return ResidentResult.success("Đã ghi đính chính; bản gốc được giữ nguyên.",saved);
        });
    }
    private static Map<String,Object> auditFields(ResidenceChange e){
        var fields=new LinkedHashMap<String,Object>();fields.put("loai_su_kien",e.loaiSuKien());fields.put("ngay_hieu_luc",e.ngayHieuLuc());fields.put("trang_thai",e.trangThaiSau());
        fields.put("ma_ho_nguon",e.maHoNguon());fields.put("ma_ho_dich",e.maHoDich());fields.put("corrects_event_id",e.correctsEventId());return fields;
    }
}
