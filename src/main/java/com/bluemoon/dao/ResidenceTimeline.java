package com.bluemoon.dao;

import com.bluemoon.models.*;
import java.sql.*;
import java.time.*;
import java.util.*;

/** Pure effective-history projection. Stored originals are never rewritten when replay changes derived states. */
final class ResidenceTimeline {
    record Row(ResidenceChange event, Instant effectiveAt, ResidenceStatus priorPresent) { }
    record State(Row row, ResidenceStatus before, ResidenceStatus after, ResidenceStatus present, String household) { }
    static final class Invalid extends RuntimeException { Invalid(String message){super(message);} }
    static boolean syntheticContext(Connection c)throws SQLException{return "1".equals(System.getenv("BLUEMOON_MYSQL_TEST"))&&c.getCatalog().endsWith("_test");}
    static ResidenceVerification verification(Connection c,long id)throws SQLException{
        try(var s=c.prepareStatement("SELECT e.loai_su_kien,p.evidence_reference,p.evidence_sha256,p.verified_by,p.evidence_kind,e.trang_thai_sau,e.previous_present_status FROM residence_changes e LEFT JOIN residence_baseline_evidence p ON p.event_id=e.id WHERE e.ma_nhan_khau=? AND e.corrects_event_id IS NULL ORDER BY e.effective_at,e.id LIMIT 1")){
            s.setLong(1,id);try(var r=s.executeQuery()){
                if(!r.next())return new ResidenceVerification(id,ResidenceVerificationStatus.UNVERIFIED,null,null,null);
                if(!"BASELINE".equals(r.getString(1)))return new ResidenceVerification(id,ResidenceVerificationStatus.NOT_REQUIRED_NEW_RESIDENT,null,null,null);
                var kind=ResidenceVerificationStatus.UNVERIFIED;
                if("VERIFIED_BQT".equals(r.getString(5)))kind=ResidenceVerificationStatus.VERIFIED_BQT;
                if("SYNTHETIC_TEST_ONLY".equals(r.getString(5))&&syntheticContext(c))kind=ResidenceVerificationStatus.SYNTHETIC_TEST_ONLY;
                if(r.getString(2)==null||r.getString(2).isBlank()||r.getString(3)==null||!r.getString(3).matches("[a-fA-F0-9]{64}")||r.getString(4)==null||r.getString(4).isBlank())kind=ResidenceVerificationStatus.UNVERIFIED;
                if("TAM_VANG".equals(r.getString(6))&&!Set.of("THUONG_TRU","TAM_TRU").contains(Objects.toString(r.getString(7),"")))kind=ResidenceVerificationStatus.UNVERIFIED;
                if(("THUONG_TRU".equals(r.getString(6))||"TAM_TRU".equals(r.getString(6)))&&!r.getString(6).equals(r.getString(7)))kind=ResidenceVerificationStatus.UNVERIFIED;
                if(kind==ResidenceVerificationStatus.VERIFIED_BQT&&(r.getString(2).contains("SYNTHETIC_TEST_ONLY")||r.getString(4).contains("SYNTHETIC_TEST_ONLY")))kind=ResidenceVerificationStatus.UNVERIFIED;
                return new ResidenceVerification(id,kind,r.getString(2),r.getString(3),r.getString(4));
            }
        }
    }
    static List<Row> load(Connection c,long id,boolean lock)throws SQLException {
        if(verification(c,id).status()==ResidenceVerificationStatus.UNVERIFIED){
            try(var s=c.prepareStatement("SELECT 1 FROM residence_changes WHERE ma_nhan_khau=? LIMIT 1")){s.setLong(1,id);try(var r=s.executeQuery()){if(r.next())throw new BaselineUnavailableException();}}
        }
        // History is immutable. Household/resident locks serialize writers; no UPDATE grant on history.
        try(var s=c.prepareStatement("SELECT * FROM residence_changes WHERE ma_nhan_khau=? ORDER BY id"+(lock?" FOR SHARE":""))){
            s.setLong(1,id);try(var r=s.executeQuery()){
                var rows=new ArrayList<Row>();while(r.next()){
                    var event=ResidenceDAO.map(r);var prior=r.getString("previous_present_status")==null?null:ResidenceStatus.valueOf(r.getString("previous_present_status"));
                    if(event.loaiSuKien()==ResidenceEventType.BASELINE&&event.trangThaiSau()==ResidenceStatus.TAM_VANG
                        &&prior!=ResidenceStatus.THUONG_TRU&&prior!=ResidenceStatus.TAM_TRU)throw new BaselineUnavailableException();
                    rows.add(new Row(event,r.getObject("effective_at",LocalDateTime.class).toInstant(ZoneOffset.UTC),prior));
                }return rows;
            }
        }
    }
    static List<State> replay(List<Row> rows) {
        var active=new LinkedHashMap<Long,Row>();var roots=new HashMap<Long,Long>();
        for(var row:rows.stream().sorted(Comparator.comparingLong(r->r.event().id())).toList()){
            var event=row.event();long root=event.id();
            if(event.correctsEventId()!=null){
                var original=active.remove(event.correctsEventId());
                if(original==null||original.event().loaiSuKien()==ResidenceEventType.BASELINE)throw new Invalid("Sự kiện gốc đã được đính chính hoặc không được phép sửa.");
                root=roots.get(event.correctsEventId());
            }
            roots.put(event.id(),root);active.put(event.id(),row);
        }
        var ordered=new ArrayList<>(active.values());ordered.sort(Comparator.comparing(Row::effectiveAt).thenComparingLong(r->roots.get(r.event().id())));
        var states=new ArrayList<State>();ResidenceStatus current=null,present=null;String household=null;Instant previous=null;
        for(var row:ordered){
            var e=row.event();var type=e.loaiSuKien();var before=current;
            if(previous!=null&&row.effectiveAt().isBefore(previous))throw new Invalid("Sai thứ tự hiệu lực.");
            if(states.isEmpty()){
                if(type==ResidenceEventType.BASELINE){current=e.trangThaiSau();present=row.priorPresent();}
                else if(type==ResidenceEventType.SINH||type==ResidenceEventType.TAM_TRU||type==ResidenceEventType.CHUYEN_DEN){
                    current=type==ResidenceEventType.TAM_TRU?ResidenceStatus.TAM_TRU:type==ResidenceEventType.SINH?ResidenceStatus.THUONG_TRU:e.trangThaiSau();present=current;
                    if(current!=ResidenceStatus.THUONG_TRU&&current!=ResidenceStatus.TAM_TRU)throw new Invalid("Trạng thái bắt đầu không hợp lệ.");
                }else throw new Invalid("Chuỗi thiếu BASELINE hoặc sự kiện tạo cư dân.");
                household=e.maHoDich();
            }else{
                if(!Objects.equals(household,e.maHoNguon()))throw new Invalid("Hộ nguồn không khớp toàn chuỗi.");
                if(!current.allowedEvents().contains(type)||type==ResidenceEventType.DINH_CHINH)throw new Invalid("Đính chính làm chuỗi transition không hợp lệ.");
                current=switch(type){
                    case CHUYEN_DI->ResidenceStatus.DA_CHUYEN_DI;case MAT->ResidenceStatus.DA_MAT;
                    case TAM_VANG->ResidenceStatus.TAM_VANG;case TRO_LAI->present;
                    case CHUYEN_HO->current;case CHUYEN_DEN->e.trangThaiSau();
                    default->throw new Invalid("Sự kiện không hợp lệ trong chuỗi.");};
                if(type==ResidenceEventType.CHUYEN_HO||type==ResidenceEventType.CHUYEN_DEN){
                    if(type==ResidenceEventType.CHUYEN_HO&&household.equals(e.maHoDich()))throw new Invalid("Chuyển hộ phải khác hộ nguồn.");
                    household=e.maHoDich();
                }else if(!Objects.equals(household,e.maHoDich()))throw new Invalid("Sự kiện này không được đổi hộ.");
                if(current==ResidenceStatus.THUONG_TRU||current==ResidenceStatus.TAM_TRU)present=current;
            }
            if(current==ResidenceStatus.TAM_VANG&&(present!=ResidenceStatus.THUONG_TRU&&present!=ResidenceStatus.TAM_TRU))throw new Invalid("Thiếu prior-status được xác minh.");
            if(household==null||household.isBlank())throw new Invalid("Thiếu hộ trong lịch sử.");
            states.add(new State(row,before,current,present,household));previous=row.effectiveAt();
        }
        return List.copyOf(states);
    }
    static State current(Connection c,long id,boolean lock)throws SQLException {var states=replay(load(c,id,lock));return states.isEmpty()?null:states.get(states.size()-1);}
}
