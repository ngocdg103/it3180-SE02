package com.bluemoon.dao;

import com.bluemoon.config.DatabaseConnection;
import com.bluemoon.models.*;
import java.sql.*;
import java.time.LocalDate;
import java.util.*;

/** US-003 persistence. RBAC/format validation belongs to ResidentUpdateService (Dev-1).
 * Household serialization is shared with US-002. No billing table is written here. */
public final class ResidentUpdateDAO implements ResidentUpdateRepository {
    private final DatabaseConnection connections;
    private final AuditTrail audit;

    /** No implicit NONE: production callers must inject SessionAuditTrail. */
    public ResidentUpdateDAO(DatabaseConnection connections, AuditTrail audit) {
        this.connections = Objects.requireNonNull(connections);
        this.audit = Objects.requireNonNull(audit);
    }

    @Override public Optional<ResidentSnapshot> findById(long id) throws SQLException {
        try (var c = connections.getConnection()) { return read(c, id, false); }
    }

    @Override public HeadEligibility headEligibility(ResidentSnapshot expected) throws SQLException {
        Objects.requireNonNull(expected);
        try (var c = connections.getConnection()) {
            c.setAutoCommit(false);
            try {
                // Same lock order and shared verified-history policy as the write transaction.
                try (var s = c.prepareStatement("SELECT ma_ho FROM households WHERE ma_ho=? FOR UPDATE")) {
                    s.setString(1, expected.resident().maHo());
                    try (var r = s.executeQuery()) { if (!r.next()) return HeadEligibility.STALE; }
                }
                var current = read(c, expected.resident().maNhanKhau(), true);
                if (current.isEmpty() || !current.orElseThrow().equals(expected)) return HeadEligibility.STALE;
                return expected.resident().isHead() || ResidenceHeadEligibility.blocked(c,
                        expected.resident().maNhanKhau(), expected.resident().maHo(), java.time.Instant.now())
                        ? HeadEligibility.INELIGIBLE : HeadEligibility.ELIGIBLE;
            } finally { c.rollback(); }
        }
    }

    static Optional<ResidentSnapshot> read(Connection c, long id, boolean lock) throws SQLException {
        try (var s = c.prepareStatement("SELECT * FROM residents WHERE ma_nhan_khau=?" + (lock ? " FOR UPDATE" : ""))) {
            s.setLong(1,id);
            try (var r=s.executeQuery()) {
                if (!r.next()) return Optional.empty();
                return Optional.of(new ResidentSnapshot(new Resident(r.getLong("ma_nhan_khau"),r.getString("ma_ho"),
                    r.getString("ho_ten"),r.getObject("ngay_sinh",LocalDate.class),Gender.valueOf(r.getString("gioi_tinh")),
                    r.getString("so_cccd"),RelationToHead.valueOf(r.getString("quan_he_chu_ho")),
                    r.getObject("ngay_chuyen_den",LocalDate.class)),r.getLong("version")));
            }
        }
    }

    @Override public UpdateOutcome apply(UpdateRequest request) throws SQLException, ResidentDuplicateException {
        Objects.requireNonNull(request);
        try (var c=connections.getConnection()) {
            c.setAutoCommit(false);
            try {
                var outcome=applyLocked(c,request);
                if (outcome instanceof Updated) c.commit(); else c.rollback();
                return outcome;
            } catch (SQLException | RuntimeException failure) {
                try { c.rollback(); } catch (SQLException rollback) { failure.addSuppressed(rollback); }
                if (failure instanceof SQLException sql) {
                    var field=ResidentDAO.duplicateField(sql);
                    if (field.isPresent()) throw new ResidentDuplicateException(field.get(),sql);
                }
                throw failure;
            }
        }
    }

    private UpdateOutcome applyLocked(Connection c,UpdateRequest request) throws SQLException {
        var expected=Objects.requireNonNull(request.expected());
        var before=expected.resident(); var replacement=Objects.requireNonNull(request.replacement());
        if (before.maNhanKhau()!=replacement.maNhanKhau() || !Objects.equals(before.maHo(),replacement.maHo())
                || !Objects.equals(before.ngayChuyenDen(),replacement.ngayChuyenDen())
                || before.quanHeChuHo()!=replacement.quanHeChuHo())
            return rejected("resident_id","Chỉ được sửa thông tin nhân thân và đổi chủ hộ có xác nhận.");
        try (var s=c.prepareStatement("SELECT ma_ho FROM households WHERE ma_ho=? FOR UPDATE")) {
            s.setString(1,before.maHo());
            try(var r=s.executeQuery()) { if(!r.next()) return rejected("ma_ho","Không tìm thấy hộ."); }
        }
        var ids=new TreeSet<Long>(); ids.add(before.maNhanKhau());
        var target=request.replacementHead();
        if(target!=null) ids.add(target.resident().maNhanKhau());
        var locked=new HashMap<Long,ResidentSnapshot>();
        for(long id:ids) read(c,id,true).ifPresent(s -> locked.put(id,s));
        var current=locked.get(before.maNhanKhau());
        if(current==null) return new Missing();
        if(!current.equals(expected)) return new Stale();
        if(target!=null) {
            var next=locked.get(target.resident().maNhanKhau());
            if(next==null) return rejected("replacement_head","Không tìm thấy người thay.");
            if(!next.equals(target)) return new Stale();
            if(ResidenceHeadEligibility.blocked(c,next.resident().maNhanKhau(),before.maHo(),java.time.Instant.now()))
                return rejected("eligibility","Replacement head requires verified present residence at replacement and final replay.");
            if(!before.isHead() || next.resident().isHead() || before.maNhanKhau()==next.resident().maNhanKhau()
                    || !before.maHo().equals(next.resident().maHo()))
                return rejected("replacement_head","Người thay phải là thành viên khác cùng hộ.");
        }
        try(var s=c.prepareStatement("SELECT ma_nhan_khau FROM residents WHERE ma_ho=? AND quan_he_chu_ho='CHU_HO' FOR UPDATE")) {
            s.setString(1,before.maHo());
            try(var r=s.executeQuery()) {
                if(!r.next() || (before.isHead() && r.getLong(1)!=before.maNhanKhau()))
                    return rejected("replacement_head","Hộ phải có đúng một chủ hộ.");
            }
        }
        // Demote before promoting to preserve the unique generated head key at every statement.
        try(var s=c.prepareStatement("UPDATE residents SET ho_ten=?,ngay_sinh=?,gioi_tinh=?,so_cccd=?,quan_he_chu_ho=? "
                + "WHERE ma_nhan_khau=? AND version=?")) {
            s.setString(1,replacement.hoTen()); s.setObject(2,replacement.ngaySinh());
            s.setString(3,replacement.gioiTinh().name()); s.setString(4,replacement.soCccd());
            s.setString(5,target==null?before.quanHeChuHo().name():"KHAC");
            s.setLong(6,before.maNhanKhau()); s.setLong(7,expected.version());
            if(s.executeUpdate()!=1) return new Stale();
        }
        if(target!=null) {
            try(var s=c.prepareStatement("UPDATE residents SET quan_he_chu_ho='CHU_HO' WHERE ma_nhan_khau=? AND version=?")) {
                s.setLong(1,target.resident().maNhanKhau()); s.setLong(2,target.version());
                if(s.executeUpdate()!=1) return new Stale();
            }
        }
        var saved=read(c,before.maNhanKhau(),true).orElseThrow();
        audit.record(c,AuditAction.RESIDENT_UPDATE,Long.toString(before.maNhanKhau()),fields(before),fields(saved.resident()));
        if(target!=null) audit.record(c,AuditAction.HOUSEHOLD_HEAD_CHANGE,before.maHo(),
            Map.of("ma_ho",before.maHo(),"ma_chu_ho_cu",before.maNhanKhau()),
            Map.of("ma_ho",before.maHo(),"ma_chu_ho_cu",before.maNhanKhau(),"ma_chu_ho_moi",target.resident().maNhanKhau()));
        return new Updated(saved);
    }
    private static Rejected rejected(String field,String message) { return new Rejected(Map.of(field,message)); }
    private static Map<String,Object> fields(Resident r) {
        var m=new LinkedHashMap<String,Object>();
        m.put("ma_nhan_khau",r.maNhanKhau());m.put("ma_ho",r.maHo());m.put("ho_ten",r.hoTen());
        m.put("ngay_sinh",r.ngaySinh());m.put("gioi_tinh",r.gioiTinh());m.put("so_cccd",r.soCccd());
        m.put("quan_he_chu_ho",r.quanHeChuHo());return m;
    }
}
