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
    private final DatabaseConnection db;
    private final AuditTrail audit;
    public ResidenceDAO(DatabaseConnection db,AuditTrail audit){this.db=Objects.requireNonNull(db);this.audit=Objects.requireNonNull(audit);}
    public ResidentResult<ResidenceHistory> history(long id)throws SQLException{
        try(var c=db.getConnection()){
            c.setAutoCommit(false);
            try {
                var resident=resident(c,id);
                if(resident==null)return missing();
                var events=events(c,id,false);
                if(events.isEmpty())return invalid("loai_su_kien","Chưa có mốc BASELINE được BQT xác nhận.");
                return ResidentResult.success("Đã tải lịch sử.",new ResidenceHistory(resident,events.get(0).trangThaiSau(),events));
            }finally{c.rollback();}
        }
    }
    private List<ResidenceChange> events(Connection c,long id,boolean lock)throws SQLException{
        try(var s=c.prepareStatement("SELECT * FROM residence_changes WHERE ma_nhan_khau=? ORDER BY ngay_hieu_luc DESC,id DESC"+(lock?" FOR UPDATE":""))){
            s.setLong(1,id);try(var r=s.executeQuery()){var result=new ArrayList<ResidenceChange>();while(r.next())result.add(map(r));return result;}
        }
    }
    private static ResidenceChange map(ResultSet r)throws SQLException{
        long correction=r.getLong("corrects_event_id");Long corrects=r.wasNull()?null:correction;
        return new ResidenceChange(r.getLong("id"),r.getLong("ma_nhan_khau"),ResidenceEventType.valueOf(r.getString("loai_su_kien")),r.getObject("ngay_hieu_luc",LocalDate.class),
            r.getString("trang_thai_truoc")==null?null:ResidenceStatus.valueOf(r.getString("trang_thai_truoc")),ResidenceStatus.valueOf(r.getString("trang_thai_sau")),
            r.getString("ma_ho_nguon"),r.getString("ma_ho_dich"),corrects,r.getString("ghi_chu"),r.getObject("recorded_at",LocalDateTime.class).toInstant(ZoneOffset.UTC),r.getString("recorded_by"));
    }
    @FunctionalInterface private interface Work<T>{ResidentResult<T> run(Connection c,Account actor)throws SQLException;}
    private <T>ResidentResult<T> transaction(Work<T> work)throws SQLException{
        var actor=SessionContext.getCurrentUser().filter(a->a.role()==Role.ADMIN).orElseThrow(()->new AccessDeniedException("Chỉ ADMIN ghi biến động."));
        try(var c=db.getConnection()){
            c.setTransactionIsolation(Connection.TRANSACTION_READ_COMMITTED);
            c.setAutoCommit(false);
            try{
                var result=work.run(c,actor);
                if(!SessionContext.getCurrentUser().filter(actor::equals).isPresent())throw new SQLException("Session changed");
                if(result.isSuccess())c.commit();else c.rollback();return result;
            }catch(SQLException|RuntimeException failure){try{c.rollback();}catch(SQLException e){failure.addSuppressed(e);}throw failure;}
        }
    }
    private Resident resident(Connection c,long id)throws SQLException{
        try(var s=c.prepareStatement("SELECT * FROM residents WHERE ma_nhan_khau=?")){s.setLong(1,id);try(var r=s.executeQuery()){
            return !r.next()?null:new Resident(id,r.getString("ma_ho"),r.getString("ho_ten"),r.getObject("ngay_sinh",LocalDate.class),Gender.valueOf(r.getString("gioi_tinh")),r.getString("so_cccd"),RelationToHead.valueOf(r.getString("quan_he_chu_ho")),r.getObject("ngay_chuyen_den",LocalDate.class));
        }}
    }
    private boolean lockHouseholds(Connection c,Collection<String> households)throws SQLException{
        for(var code:new TreeSet<>(households))try(var s=c.prepareStatement("SELECT ma_ho FROM households WHERE ma_ho=? FOR UPDATE")){
            s.setString(1,code);try(var r=s.executeQuery()){if(!r.next())return false;}
        }
        // Match US-003: household(s) before residents, resident rows in global ID order.
        try(var s=c.prepareStatement("SELECT ma_nhan_khau FROM residents WHERE ma_ho IN ("+String.join(",",Collections.nCopies(households.size(),"?"))+") ORDER BY ma_nhan_khau FOR UPDATE")){
            int i=1;for(var code:households)s.setString(i++,code);try(var r=s.executeQuery()){while(r.next()){ /* hold locks */ }}
        }return true;
    }
    public ResidentResult<ResidenceChange> confirmBaseline(long id,ResidenceStatus status,Instant now)throws SQLException{
        return transaction((c,actor)->{
            var initial=resident(c,id);if(initial==null)return missing();
            if(!lockHouseholds(c,List.of(initial.maHo())))return missing();
            if(!events(c,id,true).isEmpty())return invalid("loai_su_kien","BASELINE đã được xác nhận.");
            return append(c,actor,id,ResidenceEventType.BASELINE,now.atZone(ZONE).toLocalDate(),now,null,status,
                status==ResidenceStatus.TAM_TRU?ResidenceStatus.TAM_TRU:ResidenceStatus.THUONG_TRU,initial.maHo(),initial.maHo(),null,now);
        });
    }
    public ResidentResult<ResidenceChange> record(ResidenceChangeForm f,LocalDate day,Instant now)throws SQLException{
        return transaction((c,actor)->{
            var initial=resident(c,f.maNhanKhau());if(initial==null)return missing();
            String destination=f.loaiSuKien().needsTargetHousehold()?f.maHoDich():initial.maHo();
            if(destination==null||destination.isBlank())return invalid("ma_ho_dich","Vui lòng chọn hộ đích.");
            var households=new TreeSet<>(List.of(initial.maHo(),destination));
            if(!lockHouseholds(c,households))return invalid("ma_ho_dich","Không tìm thấy hộ đích.");
            var r=resident(c,f.maNhanKhau());
            if(!r.maHo().equals(initial.maHo()))return invalid("ma_ho_dich","Hồ sơ vừa đổi hộ. Vui lòng tải lại.");
            var history=events(c,f.maNhanKhau(),true);if(history.isEmpty())return invalid("loai_su_kien","Chưa có mốc BASELINE được BQT xác nhận.");
            var last=history.get(0);var before=last.trangThaiSau();var event=f.loaiSuKien();
            if(day.isBefore(last.ngayHieuLuc())||day.isAfter(now.atZone(ZONE).toLocalDate()))return invalid("ngay_hieu_luc","Ngày hiệu lực sai thứ tự hoặc sau hôm nay.");
            // A same-day event cannot precede the actual migration instant.
            Instant effective=day.atStartOfDay(ZONE).toInstant();
            if(last.loaiSuKien()==ResidenceEventType.BASELINE&&effective.isBefore(last.recordedAt()))effective=last.recordedAt();
            if(!before.allowedEvents().contains(event)||event==ResidenceEventType.DINH_CHINH)return invalid("loai_su_kien","Transition không hợp lệ hoặc cần luồng tạo hồ sơ US-002.");
            ResidenceStatus present;
            try(var s=c.prepareStatement("SELECT previous_present_status FROM residence_changes WHERE id=?")){s.setLong(1,last.id());try(var rows=s.executeQuery()){rows.next();present=ResidenceStatus.valueOf(rows.getString(1));}}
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
            Long replacement=null;
            if(leaves){
                var remaining=new ArrayList<Long>();
                try(var s=c.prepareStatement("SELECT r.ma_nhan_khau FROM residents r WHERE r.ma_ho=? AND r.ma_nhan_khau<>? AND (SELECT e.trang_thai_sau FROM residence_changes e WHERE e.ma_nhan_khau=r.ma_nhan_khau ORDER BY e.effective_at DESC,e.id DESC LIMIT 1) NOT IN ('DA_MAT','DA_CHUYEN_DI') ORDER BY r.ma_nhan_khau FOR UPDATE")){
                    s.setString(1,r.maHo());s.setLong(2,r.maNhanKhau());try(var rows=s.executeQuery()){while(rows.next())remaining.add(rows.getLong(1));}
                }
                // Unknown states may not be silently excluded from the head invariant.
                try(var s=c.prepareStatement("SELECT COUNT(*) FROM residents r WHERE r.ma_ho=? AND NOT EXISTS(SELECT 1 FROM residence_changes e WHERE e.ma_nhan_khau=r.ma_nhan_khau)")){
                    s.setString(1,r.maHo());try(var rows=s.executeQuery()){rows.next();if(rows.getInt(1)>0)return invalid("ma_chu_ho_moi","Cần BQT xác nhận BASELINE của các thành viên.");}
                }
                if(!remaining.isEmpty()){
                    if(f.maChuHoMoi()==null||!remaining.contains(f.maChuHoMoi()))return invalid("ma_chu_ho_moi","Phải chọn người thay cùng hộ còn cư trú.");replacement=f.maChuHoMoi();
                }
            }else if(f.maChuHoMoi()!=null)return invalid("ma_chu_ho_moi","Sự kiện này không đổi chủ hộ.");
            String relation=leaves?"KHAC":r.quanHeChuHo().name();
            if(!destination.equals(r.maHo())||event==ResidenceEventType.CHUYEN_DEN){
                try(var s=c.prepareStatement("SELECT COUNT(*) FROM residents WHERE ma_ho=? AND quan_he_chu_ho='CHU_HO'")){s.setString(1,destination);try(var rows=s.executeQuery()){rows.next();relation=rows.getInt(1)==0?"CHU_HO":"KHAC";}}
            }
            // Demote source first before promoting replacement, preserving the unique head key.
            try(var s=c.prepareStatement("UPDATE residents SET quan_he_chu_ho='KHAC' WHERE ma_nhan_khau=?")){s.setLong(1,r.maNhanKhau());s.executeUpdate();}
            if(replacement!=null)try(var s=c.prepareStatement("UPDATE residents SET quan_he_chu_ho='CHU_HO' WHERE ma_nhan_khau=?")){s.setLong(1,replacement);s.executeUpdate();}
            try(var s=c.prepareStatement("UPDATE residents SET ma_ho=?,quan_he_chu_ho=? WHERE ma_nhan_khau=?")){s.setString(1,destination);s.setString(2,relation);s.setLong(3,r.maNhanKhau());s.executeUpdate();}
            if(leaves)audit.record(c,AuditAction.HOUSEHOLD_HEAD_CHANGE,r.maHo(),Map.of("ma_ho",r.maHo(),"ma_chu_ho_cu",r.maNhanKhau()),replacement==null?Map.of("ma_ho",r.maHo()):Map.of("ma_ho",r.maHo(),"ma_chu_ho_moi",replacement));
            if("CHU_HO".equals(relation)&&(!r.isHead()||!destination.equals(r.maHo())))audit.record(c,AuditAction.HOUSEHOLD_HEAD_CHANGE,destination,null,Map.of("ma_ho",destination,"ma_chu_ho_moi",r.maNhanKhau()));
            if(after==ResidenceStatus.THUONG_TRU||after==ResidenceStatus.TAM_TRU)present=after;
            return append(c,actor,r.maNhanKhau(),event,day,effective,before,after,present,r.maHo(),destination,f.ghiChu(),now);
        });
    }
    private ResidentResult<ResidenceChange> append(Connection c,Account actor,long id,ResidenceEventType event,LocalDate day,Instant effective,ResidenceStatus before,ResidenceStatus after,ResidenceStatus present,String source,String target,String note,Instant now)throws SQLException{
        try(var s=c.prepareStatement("INSERT INTO residence_changes(ma_nhan_khau,loai_su_kien,ngay_hieu_luc,effective_at,trang_thai_truoc,trang_thai_sau,previous_present_status,ma_ho_nguon,ma_ho_dich,ghi_chu,recorded_at,recorded_by) VALUES(?,?,?,?,?,?,?,?,?,?,?,?)",Statement.RETURN_GENERATED_KEYS)){
            s.setLong(1,id);s.setString(2,event.name());s.setObject(3,day);s.setObject(4,LocalDateTime.ofInstant(effective,ZoneOffset.UTC));s.setString(5,before==null?null:before.name());s.setString(6,after.name());s.setString(7,present.name());s.setString(8,source);s.setString(9,target);s.setString(10,note);s.setObject(11,LocalDateTime.ofInstant(now,ZoneOffset.UTC));s.setString(12,actor.username());s.executeUpdate();
            long key;try(var keys=s.getGeneratedKeys()){keys.next();key=keys.getLong(1);}
            audit.record(c,AuditAction.RESIDENCE_CHANGE,Long.toString(id),before==null?null:Map.of("trang_thai",before),Map.of("loai_su_kien",event,"ngay_hieu_luc",day,"trang_thai",after,"ma_ho_nguon",source,"ma_ho_dich",target));
            return ResidentResult.success("Đã ghi biến động.",new ResidenceChange(key,id,event,day,before,after,source,target,null,note,now,actor.username()));
        }
    }
    private static <T>ResidentResult<T> invalid(String field,String text){return ResidentResult.failure(ResidentResult.Status.VALIDATION_ERROR,text,Map.of(field,text));}
    private static <T>ResidentResult<T> missing(){return ResidentResult.failure(ResidentResult.Status.NOT_FOUND,"Không tìm thấy nhân khẩu.",Map.of());}

    /** One state/household per identity at 00:00 Bangkok. Unknown pre-baseline history fails closed. */
    public static Map<String,Integer> countsAt(Connection c,YearMonth month)throws SQLException{
        var cutoff=LocalDateTime.ofInstant(month.atDay(1).atStartOfDay(ZONE).toInstant(),ZoneOffset.UTC);
        try(var s=c.prepareStatement("SELECT COUNT(*) FROM residents r WHERE NOT EXISTS(SELECT 1 FROM residence_changes e WHERE e.ma_nhan_khau=r.ma_nhan_khau AND e.effective_at<=?)")){
            s.setObject(1,cutoff);try(var r=s.executeQuery()){r.next();if(r.getInt(1)>0)throw new SQLException("Unverified residence history at monthly cutoff");}
        }
        var result=new HashMap<String,Integer>();
        try(var s=c.prepareStatement("SELECT e.ma_ho_dich,COUNT(*) FROM residence_changes e WHERE e.effective_at<=? AND e.trang_thai_sau IN ('THUONG_TRU','TAM_TRU') AND NOT EXISTS(SELECT 1 FROM residence_changes newer WHERE newer.ma_nhan_khau=e.ma_nhan_khau AND newer.effective_at<=? AND (newer.effective_at>e.effective_at OR (newer.effective_at=e.effective_at AND newer.id>e.id))) GROUP BY e.ma_ho_dich")){
            s.setObject(1,cutoff);s.setObject(2,cutoff);try(var r=s.executeQuery()){while(r.next())result.put(r.getString(1),r.getInt(2));}
        }return Map.copyOf(result);
    }
}
