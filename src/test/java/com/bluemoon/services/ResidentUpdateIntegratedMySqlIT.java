package com.bluemoon.services;

import com.bluemoon.dao.*;
import com.bluemoon.models.*;
import static org.junit.jupiter.api.Assertions.*;
import java.nio.file.*;
import java.util.*;
import java.sql.*;

/** Adapter only: runs Dev-1's unchanged 13 assertions against Dev-2's real DAO. */
class ResidentUpdateIntegratedMySqlIT extends AbstractResidentUpdateMySqlIT {
    void sql(String text) throws Exception {try(var c=connections.getConnection();var s=c.createStatement()){s.execute(text);}}
    void script(String path) throws Exception {
        var text=Files.readString(Path.of(path)).replaceAll("(?m)^\\s*--.*$","");
        try(var c=connections.getConnection();var s=c.createStatement()){for(var q:text.split(";"))if(!q.isBlank())s.execute(q);}
    }
    @Override protected Fixture installAndSeed() throws Exception {
        for(var path:List.of("database/schema.sql","database/migrations/us001_household_apartment.sql",
                "database/migrations/us002_residents.sql","database/migrations/us003_resident_version.sql",
                "database/migrations/us005_fee_types.sql","database/migrations/us007_billing.sql","database/migrations/us019_audit_log.sql"))script(path);
        releaseFixture();
        script("database/migrations/us004_residence_history.sql");
        script("database/migrations/us004_completion.sql");
        script("database/migrations/us001_seed.sql");script("database/migrations/us002_seed.sql");
        sql("INSERT IGNORE INTO users(id,username,password_hash,ho_ten,role) VALUES(71,'fee-test','synthetic-only','Test Admin','ADMIN')");
        sql("INSERT INTO fee_types(ma_loai_thu,ten_loai_thu,loai_thu,phuong_thuc_tinh) VALUES('TEST_FEE','Test fee','BAT_BUOC','THEO_NHAN_KHAU')");
        sql("INSERT INTO billing_periods(ky_thu,han_nop,created_by,created_at,so_hoa_don,tong_tien) VALUES('2026-11','2026-12-15',71,NOW(),1,30000)");
        sql("INSERT INTO invoices(ma_hoa_don,ky_thu,ma_ho,so_can_ho,dien_tich,so_nhan_khau,tong_tien,han_nop,created_at) SELECT 'TEST-INV','2026-11',h.ma_ho,h.so_can_ho,a.dien_tich,3,30000,'2026-12-15',NOW() FROM households h JOIN apartments a ON a.so_can_ho=h.so_can_ho WHERE h.ma_ho='HK-1002'");
        sql("INSERT INTO invoice_lines VALUES('TEST-INV','TEST_FEE','Test fee','THEO_NHAN_KHAU',3,10000,'2026-11-01',30000)");
        var residents=new ResidentDAO(connections);
        for(var household:List.of("HK-1002","HK-0101","HK-0508"))
            for(var resident:residents.findByMaHo(household))
                confirmSyntheticBaseline(resident.maNhanKhau(),ResidenceStatus.THUONG_TRU,ResidenceStatus.THUONG_TRU);
        sql("TRUNCATE audit_logs");
        var head=residents.findHead("HK-1002").orElseThrow();
        var member=residents.findByMaHo("HK-1002").stream().filter(r->!r.isHead() && r.soCccd()!=null).findFirst().orElseThrow();
        var other=residents.findHead("HK-0101").orElseThrow();
        return new Fixture(serviceWithAudit(new SessionAuditTrail()),head.maNhanKhau(),member.maNhanKhau(),other.maNhanKhau());
    }
    @Override protected ResidentUpdateService serviceWithAudit(AuditTrail audit) {
        var auth=new RoleBasedAuthorizationService(null);
        return new ResidentUpdateServiceImpl(new ResidentServiceImpl(new ResidentDAO(connections,audit),new HouseholdDAO(connections,audit),auth,clock),new ResidentUpdateDAO(connections,audit),auth,clock);
    }
    void confirmSyntheticBaseline(long id,ResidenceStatus status,ResidenceStatus prior) {
        var baseline=new ResidenceServiceImpl(new ResidenceDAO(connections,new SessionAuditTrail()),
                new RoleBasedAuthorizationService(null),java.time.Clock.fixed(
                    java.time.Instant.parse("2026-11-15T00:00:00Z"),ResidenceDAO.ZONE),
                BaselineEvidenceVerifier.syntheticTestOnly(f -> "SYNTHETIC_TEST_ONLY/us003-integration".equals(f.evidenceReference())));
        var result=baseline.confirmBaseline(new ResidenceBaselineForm(id,status,prior,
                "SYNTHETIC_TEST_ONLY/us003-integration","a".repeat(64),"SYNTHETIC_TEST_ONLY",
                ResidenceVerificationStatus.SYNTHETIC_TEST_ONLY));
        assertTrue(result.isSuccess(),result.message());
    }
    @Override protected void releaseFixture() throws Exception {
        sql("TRUNCATE audit_logs");
        sql("DROP TABLE IF EXISTS residence_baseline_evidence");
        sql("DROP TABLE IF EXISTS residence_registration_requests");
        try(var c=connections.getConnection();var tables=c.getMetaData().getTables(
                c.getCatalog(),null,"residence_changes",new String[]{"TABLE"})) {
            if(tables.next())sql("TRUNCATE residence_changes");
        }
        for(var table:List.of("invoice_lines","invoices","billing_periods","residents","households","apartments","fee_types"))sql("DELETE FROM "+table);
    }
}
