package com.bluemoon.dao;

import com.bluemoon.config.DatabaseConnection;
import com.bluemoon.models.*;
import com.bluemoon.services.*;
import java.sql.*;
import java.time.*;
import java.util.*;

/** Draft US-004 backend. No production wiring until correction/new-person integration is accepted. */
public final class ResidenceDAO {
    public static final ZoneId ZONE=ZoneId.of("Asia/Bangkok");
    final DatabaseConnection db;
    final AuditTrail audit;
    private final java.util.function.Supplier<Optional<Account>> session;
    public ResidenceDAO(DatabaseConnection db,AuditTrail audit){this(db,audit,SessionContext::getCurrentUser);}
    /** Protected operator composition derives actor from authoritative core Auth, never desktop cache. */
    public ResidenceDAO(DatabaseConnection db,AuditTrail audit,java.util.function.Supplier<Optional<Account>> session){this.db=Objects.requireNonNull(db);this.audit=Objects.requireNonNull(audit);this.session=Objects.requireNonNull(session);}
    public HouseholdRepository households(){return new HouseholdDAO(db);}
    public ResidentResult<ResidenceVerification> verification(long id)throws SQLException {
        try(var c=db.getConnection()){if(resident(c,id)==null)return missing();return ResidentResult.success("Trạng thái xác minh.",ResidenceTimeline.verification(c,id));}
    }
    public ResidentResult<ResidenceHistory> history(long id)throws SQLException{
        try(var c=db.getConnection()){
            c.setAutoCommit(false);
            try {
                var resident=resident(c,id);
                if(resident==null)return missing();
                var events=events(c,id,false);
                if(events.isEmpty())return invalid("baseline","Chưa có lịch sử được xác minh.");
                var current=ResidenceTimeline.current(c,id,false);
                return ResidentResult.success("Đã tải lịch sử.",new ResidenceHistory(resident,current.after(),events));
            }finally{c.rollback();}
        }
    }
    private List<ResidenceChange> events(Connection c,long id,boolean lock)throws SQLException{
        try(var s=c.prepareStatement("SELECT * FROM residence_changes WHERE ma_nhan_khau=? ORDER BY ngay_hieu_luc DESC,id DESC"+(lock?" FOR UPDATE":""))){
            s.setLong(1,id);try(var r=s.executeQuery()){var result=new ArrayList<ResidenceChange>();while(r.next())result.add(map(r));return result;}
        }
    }
    static ResidenceChange map(ResultSet r)throws SQLException{
        long correction=r.getLong("corrects_event_id");Long corrects=r.wasNull()?null:correction;
        return new ResidenceChange(r.getLong("id"),r.getLong("ma_nhan_khau"),ResidenceEventType.valueOf(r.getString("loai_su_kien")),r.getObject("ngay_hieu_luc",LocalDate.class),
            r.getString("trang_thai_truoc")==null?null:ResidenceStatus.valueOf(r.getString("trang_thai_truoc")),ResidenceStatus.valueOf(r.getString("trang_thai_sau")),
            r.getString("ma_ho_nguon"),r.getString("ma_ho_dich"),corrects,r.getString("ghi_chu"),r.getObject("recorded_at",LocalDateTime.class).toInstant(ZoneOffset.UTC),r.getString("recorded_by"));
    }
    @FunctionalInterface interface Work<T>{ResidentResult<T> run(Connection c,Account actor)throws SQLException;}
    <T>ResidentResult<T> transaction(Work<T> work)throws SQLException{
        var actor=session.get().filter(a->a.role()==Role.ADMIN).orElseThrow(()->new AccessDeniedException("Chỉ ADMIN ghi biến động."));
        try(var c=db.getConnection()){
            c.setTransactionIsolation(Connection.TRANSACTION_READ_COMMITTED);
            c.setAutoCommit(false);
            try{
                var result=work.run(c,actor);
                if(!session.get().filter(actor::equals).isPresent())throw new SQLException("Session changed");
                if(result.isSuccess())c.commit();else c.rollback();return result;
            }catch(SQLException|RuntimeException failure){try{c.rollback();}catch(SQLException e){failure.addSuppressed(e);}throw failure;}
        }
    }
    Resident resident(Connection c,long id)throws SQLException{
        try(var s=c.prepareStatement("SELECT * FROM residents WHERE ma_nhan_khau=?")){s.setLong(1,id);try(var r=s.executeQuery()){
            return !r.next()?null:new Resident(id,r.getString("ma_ho"),r.getString("ho_ten"),r.getObject("ngay_sinh",LocalDate.class),Gender.valueOf(r.getString("gioi_tinh")),r.getString("so_cccd"),RelationToHead.valueOf(r.getString("quan_he_chu_ho")),r.getObject("ngay_chuyen_den",LocalDate.class));
        }}
    }
    boolean lockHouseholds(Connection c,Collection<String> households)throws SQLException{
        for(var code:new TreeSet<>(households))try(var s=c.prepareStatement("SELECT ma_ho FROM households WHERE ma_ho=? FOR UPDATE")){
            s.setString(1,code);try(var r=s.executeQuery()){if(!r.next())return false;}
        }
        // Match US-003: household(s) before residents, resident rows in global ID order.
        try(var s=c.prepareStatement("SELECT ma_nhan_khau FROM residents WHERE ma_ho IN ("+String.join(",",Collections.nCopies(households.size(),"?"))+") ORDER BY ma_nhan_khau FOR UPDATE")){
            int i=1;for(var code:households)s.setString(i++,code);try(var r=s.executeQuery()){while(r.next()){ /* hold locks */ }}
        }return true;
    }
    public ResidentResult<ResidenceChange> confirmBaseline(long id,ResidenceStatus status,Instant now)throws SQLException{
        return invalid("baseline","Cần ResidenceBaselineForm kèm bằng chứng BQT; không tự suy đoán prior-status.");
    }
    public ResidentResult<List<Long>> headCandidates(long id,ResidenceEventType type,LocalDate day)throws SQLException {
        return transaction((c,actor)->{
            var initial=ResidentUpdateDAO.read(c,id,false).orElse(null);if(initial==null)return missing();
            if(!lockHouseholds(c,List.of(initial.resident().maHo())))return missing();
            var current=ResidentUpdateDAO.read(c,id,true).orElse(null);
            if(!initial.equals(current))return invalid(ResidenceErrors.VERSION,ResidenceErrors.STALE);
            var resident=current.resident();
            var state=ResidenceTimeline.current(c,id,true);
            if(state==null)return invalid("baseline","Chưa có lịch sử được xác minh.");
            if(!resident.isHead()||!type.headLeaves()||!state.after().allowedEvents().contains(type))
                return invalid("loai_su_kien","Sự kiện không cần hoặc không cho phép thay chủ hộ.");
            if(day.isBefore(state.row().event().ngayHieuLuc()))return invalid("ngay_hieu_luc","Ngày hiệu lực sai thứ tự lịch sử.");
            var effective=day.atStartOfDay(ZONE).toInstant();
            var last=state.row().event();
            if(last.loaiSuKien()==ResidenceEventType.BASELINE&&effective.isBefore(last.recordedAt()))effective=last.recordedAt();
            var result=new ArrayList<Long>();
            try(var s=c.prepareStatement("SELECT ma_nhan_khau FROM residents WHERE ma_ho=? AND ma_nhan_khau<>? ORDER BY ma_nhan_khau")) {
                s.setString(1,resident.maHo());s.setLong(2,id);
                try(var rows=s.executeQuery()){while(rows.next()) {
                    long candidate=rows.getLong(1);
                    if(!ResidenceHeadEligibility.blocked(c,candidate,resident.maHo(),effective))result.add(candidate);
                }}
            }
            return ResidentResult.success("Đã tải người thay chủ hộ đủ điều kiện.",List.copyOf(result));
        });
    }
    public ResidentResult<ResidenceChange> record(ResidenceChangeForm f,LocalDate day,Instant now)throws SQLException{
        return transaction((c,actor)->{
            var expected=new TreeMap<Long,ResidentSnapshot>();
            var ids=new TreeSet<Long>(f.expectedVersions().keySet());ids.add(f.maNhanKhau());if(f.maChuHoMoi()!=null)ids.add(f.maChuHoMoi());
            for(long id:ids){
                var snapshot=ResidentUpdateDAO.read(c,id,false).orElse(null);
                if(snapshot==null)return id==f.maNhanKhau()?missing():invalid(ResidenceErrors.ELIGIBILITY,ResidenceErrors.INELIGIBLE);
                expected.put(id,snapshot);
            }
            if(f.maChuHoMoi()!=null&&!expected.get(f.maChuHoMoi()).resident().maHo().equals(expected.get(f.maNhanKhau()).resident().maHo()))
                return invalid(ResidenceErrors.ELIGIBILITY,ResidenceErrors.INELIGIBLE);
            var initial=resident(c,f.maNhanKhau());if(initial==null)return missing();
            String destination=f.loaiSuKien().needsTargetHousehold()?f.maHoDich():initial.maHo();
            if(destination==null||destination.isBlank())return invalid("ma_ho_dich","Vui lòng chọn hộ đích.");
            var households=new TreeSet<>(List.of(initial.maHo(),destination));
            if(!lockHouseholds(c,households))return invalid("ma_ho_dich","Không tìm thấy hộ đích.");
            var versions=new HashMap<Long,Long>();
            for(var entry:expected.entrySet()) {
                var locked=ResidentUpdateDAO.read(c,entry.getKey(),true).orElse(null);
                if(!entry.getValue().equals(locked)||
                    (f.expectedVersions().containsKey(entry.getKey())&&f.expectedVersions().get(entry.getKey())!=locked.version()))
                    return invalid(ResidenceErrors.VERSION,ResidenceErrors.STALE);
                versions.put(entry.getKey(),locked.version());
            }
            var r=resident(c,f.maNhanKhau());
            if(!r.maHo().equals(initial.maHo()))return invalid("ma_ho_dich","Hồ sơ vừa đổi hộ. Vui lòng tải lại.");
            var state=ResidenceTimeline.current(c,f.maNhanKhau(),true);if(state==null)return invalid("baseline","Chưa có lịch sử được xác minh.");
            var last=state.row().event();var before=state.after();var event=f.loaiSuKien();
            if(day.isBefore(last.ngayHieuLuc())||day.isAfter(now.atZone(ZONE).toLocalDate()))return invalid("ngay_hieu_luc","Ngày hiệu lực sai thứ tự hoặc sau hôm nay.");
            // A same-day event cannot precede the actual migration instant.
            Instant effective=day.atStartOfDay(ZONE).toInstant();
            if(last.loaiSuKien()==ResidenceEventType.BASELINE&&effective.isBefore(last.recordedAt()))effective=last.recordedAt();
            if(!before.allowedEvents().contains(event)||event==ResidenceEventType.DINH_CHINH)return invalid("loai_su_kien","Transition không hợp lệ hoặc cần luồng tạo hồ sơ US-002.");
            ResidenceStatus present=state.present();
            var after=switch(event){
                case CHUYEN_DI->ResidenceStatus.DA_CHUYEN_DI;case MAT->ResidenceStatus.DA_MAT;case TAM_VANG->ResidenceStatus.TAM_VANG;
                case TRO_LAI->present;case CHUYEN_HO->before;
                case CHUYEN_DEN->f.trangThaiMoi();default->null;};
            if(after==null||(event==ResidenceEventType.CHUYEN_DEN&&after!=ResidenceStatus.THUONG_TRU&&after!=ResidenceStatus.TAM_TRU))return invalid("trang_thai_moi","Trạng thái cư trú không hợp lệ.");
            if(event==ResidenceEventType.CHUYEN_HO&&destination.equals(r.maHo()))return invalid("ma_ho_dich","Hộ đích phải khác hộ nguồn.");
            // Avoid moving into a vacant apartment, matching US-002.
            if(!destination.equals(r.maHo()))try(var s=c.prepareStatement("SELECT a.trang_thai FROM apartments a JOIN households h ON h.so_can_ho=a.so_can_ho WHERE h.ma_ho=?")){
                s.setString(1,destination);try(var rows=s.executeQuery()){rows.next();if("CAN_HO_TRONG".equals(rows.getString(1)))return invalid("ma_ho_dich","Căn hộ đích đang trống.");}
            }
            boolean leaves=event.headLeaves()&&r.isHead();
            if(f.maChuHoMoi()!=null&&ResidenceHeadEligibility.blocked(c,f.maChuHoMoi(),r.maHo(),effective))return invalid("eligibility",com.bluemoon.services.ResidenceErrors.INELIGIBLE);
            Long replacement=null;
            if(leaves){
                var remaining=new ArrayList<Long>();
                try(var s=c.prepareStatement("SELECT ma_nhan_khau FROM residents WHERE ma_ho=? AND ma_nhan_khau<>? ORDER BY ma_nhan_khau FOR UPDATE")){
                    s.setString(1,r.maHo());s.setLong(2,r.maNhanKhau());try(var rows=s.executeQuery()){while(rows.next()){
                        var member=ResidenceTimeline.current(c,rows.getLong(1),true);
                        if(member==null)return invalid("baseline","Cần xác minh lịch sử của các thành viên.");
                        if(member.after()!=ResidenceStatus.DA_MAT&&member.after()!=ResidenceStatus.DA_CHUYEN_DI)remaining.add(rows.getLong(1));
                    }}
                }
                if(!remaining.isEmpty()){
                    if(f.maChuHoMoi()==null||!remaining.contains(f.maChuHoMoi()))return invalid("ma_chu_ho_moi","Phải chọn người thay cùng hộ còn cư trú.");replacement=f.maChuHoMoi();
                }else if(f.maChuHoMoi()!=null)return invalid("ma_chu_ho_moi","Hộ không còn thành viên để chọn người thay.");
            }else if(f.maChuHoMoi()!=null)return invalid("ma_chu_ho_moi","Sự kiện này không đổi chủ hộ.");
            String relation=leaves?"KHAC":r.quanHeChuHo().name();
            if(!destination.equals(r.maHo())||event==ResidenceEventType.CHUYEN_DEN){
                try(var s=c.prepareStatement("SELECT COUNT(*) FROM residents WHERE ma_ho=? AND quan_he_chu_ho='CHU_HO'")){s.setString(1,destination);try(var rows=s.executeQuery()){rows.next();relation=rows.getInt(1)==0?"CHU_HO":"KHAC";}}
            }
            if("CHU_HO".equals(relation)&&(!r.isHead()||!destination.equals(r.maHo()))
                &&after!=ResidenceStatus.THUONG_TRU&&after!=ResidenceStatus.TAM_TRU)
                return invalid("eligibility",com.bluemoon.services.ResidenceErrors.INELIGIBLE);
            // Demote source first before promoting replacement, preserving the unique head key.
            if(!updateVersioned(c,r.maNhanKhau(),r.maHo(),"KHAC",versions))return invalid(ResidenceErrors.VERSION,ResidenceErrors.STALE);
            if(replacement!=null&&!updateVersioned(c,replacement,r.maHo(),"CHU_HO",versions))return invalid(ResidenceErrors.VERSION,ResidenceErrors.STALE);
            if(!updateVersioned(c,r.maNhanKhau(),destination,relation,versions))return invalid(ResidenceErrors.VERSION,ResidenceErrors.STALE);
            if(leaves)audit.record(c,AuditAction.HOUSEHOLD_HEAD_CHANGE,r.maHo(),Map.of("ma_ho",r.maHo(),"ma_chu_ho_cu",r.maNhanKhau()),replacement==null?Map.of("ma_ho",r.maHo()):Map.of("ma_ho",r.maHo(),"ma_chu_ho_moi",replacement));
            if("CHU_HO".equals(relation)&&(!r.isHead()||!destination.equals(r.maHo())))audit.record(c,AuditAction.HOUSEHOLD_HEAD_CHANGE,destination,null,Map.of("ma_ho",destination,"ma_chu_ho_moi",r.maNhanKhau()));
            if(after==ResidenceStatus.THUONG_TRU||after==ResidenceStatus.TAM_TRU)present=after;
            return append(c,actor,r.maNhanKhau(),event,day,effective,before,after,present,r.maHo(),destination,f.ghiChu(),now);
        });
    }
    private boolean updateVersioned(Connection c,long id,String household,String relation,Map<Long,Long> versions)throws SQLException {
        try(var s=c.prepareStatement("UPDATE residents SET ma_ho=?,quan_he_chu_ho=? WHERE ma_nhan_khau=? AND version=?")) {
            s.setString(1,household);s.setString(2,relation);s.setLong(3,id);s.setLong(4,versions.get(id));
            if(s.executeUpdate()!=1)return false;
        }
        versions.put(id,ResidentUpdateDAO.read(c,id,true).orElseThrow().version());return true;
    }
    ResidentResult<ResidenceChange> append(Connection c,Account actor,long id,ResidenceEventType event,LocalDate day,Instant effective,ResidenceStatus before,ResidenceStatus after,ResidenceStatus present,String source,String target,String note,Instant now)throws SQLException{
        try(var s=c.prepareStatement("INSERT INTO residence_changes(ma_nhan_khau,loai_su_kien,ngay_hieu_luc,effective_at,trang_thai_truoc,trang_thai_sau,previous_present_status,ma_ho_nguon,ma_ho_dich,ghi_chu,recorded_at,recorded_by) VALUES(?,?,?,?,?,?,?,?,?,?,?,?)",Statement.RETURN_GENERATED_KEYS)){
            s.setLong(1,id);s.setString(2,event.name());s.setObject(3,day);s.setObject(4,LocalDateTime.ofInstant(effective,ZoneOffset.UTC));s.setString(5,before==null?null:before.name());s.setString(6,after.name());s.setString(7,present==null?null:present.name());s.setString(8,source);s.setString(9,target);s.setString(10,note);s.setObject(11,LocalDateTime.ofInstant(now,ZoneOffset.UTC));s.setString(12,actor.username());s.executeUpdate();
            long key;try(var keys=s.getGeneratedKeys()){keys.next();key=keys.getLong(1);}
            audit.record(c,AuditAction.RESIDENCE_CHANGE,Long.toString(id),before==null?null:Map.of("trang_thai",before),Map.of("loai_su_kien",event,"ngay_hieu_luc",day,"trang_thai",after,"ma_ho_nguon",source,"ma_ho_dich",target));
            return ResidentResult.success("Đã ghi biến động.",new ResidenceChange(key,id,event,day,before,after,source,target,null,note,now,actor.username()));
        }
    }
    static <T>ResidentResult<T> invalid(String field,String text){return ResidentResult.failure(ResidentResult.Status.VALIDATION_ERROR,text,Map.of(field,text));}
    static <T>ResidentResult<T> missing(){return ResidentResult.failure(ResidentResult.Status.NOT_FOUND,"Không tìm thấy nhân khẩu.",Map.of());}

    /** One state/household per identity at 00:00 Bangkok. Unknown pre-baseline history fails closed. */
    public static Map<String,Integer> countsAt(Connection c,YearMonth month)throws SQLException{
        var cutoff=month.atDay(1).atStartOfDay(ZONE).toInstant();
        var result=new HashMap<String,Integer>();
        try(var s=c.createStatement();var residents=s.executeQuery("SELECT ma_nhan_khau FROM residents")){
            while(residents.next()){
                var timeline=ResidenceTimeline.replay(ResidenceTimeline.load(c,residents.getLong(1),false));
                if(timeline.isEmpty())throw new BaselineUnavailableException();
                var first=timeline.get(0);
                if(first.row().effectiveAt().isAfter(cutoff)){
                    if(first.row().event().loaiSuKien()==ResidenceEventType.BASELINE)throw new BaselineUnavailableException();
                    continue; // Verified new-person event after cutoff means this identity did not yet reside here.
                }
                ResidenceTimeline.State state=null;for(var v:timeline)if(!v.row().effectiveAt().isAfter(cutoff))state=v;
                if(state.after()==ResidenceStatus.THUONG_TRU||state.after()==ResidenceStatus.TAM_TRU)result.merge(state.household(),1,Integer::sum);
            }
        }return Map.copyOf(result);
    }
}
