package com.bluemoon.dao;

import com.bluemoon.config.*;
import com.bluemoon.models.*;
import com.bluemoon.models.FeeCatalog.*;
import java.lang.reflect.*;
import java.math.BigDecimal;
import java.nio.file.*;
import java.sql.*;
import java.time.LocalDate;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import static org.junit.jupiter.api.Assertions.*;

/** Fresh explicit catalog only; never DROP DATABASE, disable FKs or touch external fixture rows. */
@EnabledIfEnvironmentVariable(named="BLUEMOON_MYSQL_TEST",matches="1")
class FeeCatalogMySqlIT {
    static DatabaseConnection db;
    static final LocalDate DAY=LocalDate.of(2026,12,14);
    static final String LONG_CODE="CAT021_"+"X".repeat(13);
    static final List<String> CODES=List.of("CAT021_A","CAT021_B","CAT021_MISS","CAT021_OFF","CAT021_VOL",LONG_CODE);
    FeeCatalogDAO dao;
    @BeforeAll static void freshSchema() throws Exception {
        db=new DatabaseConnection(DatabaseConfig.load());
        try(var c=db.getConnection();var s=c.createStatement()){
            assertEquals(System.getenv("BLUEMOON_CATALOG_TEST_DB"),c.getCatalog());
            assertTrue(c.getCatalog().matches("bm_us021_[a-z0-9_]+_test"));
            assertEquals("MySQL",c.getMetaData().getDatabaseProductName());assertEquals(8,c.getMetaData().getDatabaseMajorVersion());
            try(var r=s.executeQuery("SHOW TABLES")){assertFalse(r.next(),"US-021 fixture requires a newly created empty schema");}
            for(var file:List.of("database/schema.sql","database/migrations/us001_household_apartment.sql","database/migrations/us002_residents.sql","database/migrations/us005_fee_types.sql","database/migrations/us006_fee_rates.sql","database/migrations/us007_billing.sql","database/migrations/us008_receipts.sql")){
                var sql=Files.readString(Path.of(file)).replaceAll("(?m)^\\s*--.*$","");
                for(var command:sql.split(";"))if(!command.isBlank())s.execute(command);
            }
            // Nonempty synthetic billing/receipt/credit sentinels; US-021 must leave these byte-for-byte unchanged.
            s.executeUpdate("INSERT INTO users(id,username,password_hash,ho_ten,role) VALUES(900,'catalog-fixture','!no-login','SYNTHETIC_TEST_ONLY','ADMIN')");
            s.executeUpdate("INSERT INTO apartments VALUES('P0201',2,50.00,'DANG_O')");
            s.executeUpdate("INSERT INTO households(ma_ho,so_can_ho,ngay_nhan_nha) VALUES('CAT-SENTINEL','P0201','2026-01-01')");
            s.executeUpdate("INSERT INTO billing_periods VALUES('2026-12','2026-12-31','DA_PHAT_HANH',1,0,100,900,'2026-12-01 00:00:00')");
            s.executeUpdate("INSERT INTO invoices(ma_hoa_don,ky_thu,ma_ho,so_can_ho,dien_tich,so_nhan_khau,tong_tien,da_thanh_toan,trang_thai,han_nop,created_at) VALUES('CAT-INVOICE','2026-12','CAT-SENTINEL','P0201',50,1,100,40,'DONG_THIEU','2026-12-31','2026-12-01 00:00:00')");
            s.executeUpdate("INSERT INTO phieu_thu VALUES('CAT-RECEIPT','00000000-0000-0000-0000-000000000021','CAT-INVOICE','SYNTHETIC TEST',40,'2026-12-02','TIEN_MAT',NULL,900,'2026-12-02 00:00:00')");
            s.executeUpdate("INSERT INTO apartment_credit VALUES('P0201',10)");
        }
    }
    static void sql(String text,Object... values) throws Exception {try(var c=db.getConnection();var s=c.prepareStatement(text)){for(int i=0;i<values.length;i++)s.setObject(i+1,values[i]);s.executeUpdate();}}
    static void clean() throws Exception {for(var code:CODES){sql("DELETE FROM fee_rates WHERE ma_loai_thu=?",code);sql("DELETE FROM fee_types WHERE ma_loai_thu=?",code);}}
    @BeforeEach void fixture() throws Exception {
        clean();dao=new FeeCatalogDAO(db);
        for(var code:CODES){boolean voluntary=code.endsWith("VOL");sql("INSERT INTO fee_types VALUES(?,?,?,?,?,?)",code,
                code.endsWith("B")?" \t=SUM(1,2)\n\"Phí 😀\"":"Phí thử "+code,voluntary?"DONG_GOP":"BAT_BUOC",voluntary?"TU_NGUYEN":"THEO_CAN_HO",voluntary?BigDecimal.ZERO:new BigDecimal("9999.99"),code.endsWith("OFF")?"NGUNG_AP_DUNG":"DANG_AP_DUNG");}
        rate("CAT021_A","10.10",LocalDate.of(2026,1,1));rate("CAT021_A","20.20",DAY);rate("CAT021_A","30.30",DAY.plusYears(1));
        rate("CAT021_B","12345678901234567.89",DAY);rate("CAT021_OFF","15.00",LocalDate.of(2025,1,1));
        rate("CAT021_VOL","88.88",DAY); // Legacy stray price must never become a required contribution amount.
    }
    @AfterEach void cleanup() throws Exception {clean();}
    static void rate(String code,String amount,LocalDate day) throws Exception {sql("INSERT INTO fee_rates(ma_loai_thu,don_gia,ngay_ap_dung) VALUES(?,?,?)",code,new BigDecimal(amount),day);}
    static Row find(Snapshot s,String code){return s.rows().stream().filter(r->r.maKhoanThu().equals(code)).findFirst().orElseThrow();}
    static Filter all(LocalDate date){return new Filter(date,null,null);}
    static Map<String,List<String>> database() throws Exception {
        var result=new TreeMap<String,List<String>>();try(var c=db.getConnection();var s=c.createStatement()){
            var tables=new ArrayList<String>();try(var r=s.executeQuery("SHOW TABLES")){while(r.next())tables.add(r.getString(1));}
            for(var table:tables){var lines=new ArrayList<String>();try(var r=s.executeQuery("SELECT * FROM `"+table+"`")){while(r.next()){var line=new ArrayList<String>();for(int i=1;i<=r.getMetaData().getColumnCount();i++)line.add(r.getString(i));lines.add(line.toString());}}Collections.sort(lines);result.put(table,lines);}
        }return result;
    }
    @Test void exactBeforeAfterAndDateBoundsChooseLatestRate() throws Exception {
        assertEquals(PriceState.CHUA_CO_GIA,find(dao.preview(all(LocalDate.of(1000,1,1))),"CAT021_A").tinhTrangGia());
        assertEquals(new BigDecimal("10.10"),find(dao.preview(all(DAY.minusDays(1))),"CAT021_A").donGiaHieuLuc());
        assertEquals(new BigDecimal("20.20"),find(dao.preview(all(DAY)),"CAT021_A").donGiaHieuLuc());
        assertEquals(new BigDecimal("20.20"),find(dao.preview(all(DAY.plusDays(1))),"CAT021_A").donGiaHieuLuc());
        assertEquals(new BigDecimal("30.30"),find(dao.preview(all(LocalDate.of(9999,12,31))),"CAT021_A").donGiaHieuLuc());
    }
    @Test void currentStatusAndKindFiltersAreConjunctiveAndSorted() throws Exception {
        var snapshot=dao.preview(new Filter(DAY,FeeKind.BAT_BUOC,FeeStatus.DANG_AP_DUNG));
        assertEquals(4,snapshot.rows().size());assertTrue(snapshot.rows().stream().allMatch(r->r.loai()==FeeKind.BAT_BUOC&&r.trangThaiHienTai()==FeeStatus.DANG_AP_DUNG));
        var codes=snapshot.rows().stream().map(Row::maKhoanThu).toList();assertEquals(codes.stream().sorted().toList(),codes);
        assertEquals(1,dao.preview(new Filter(LocalDate.of(1000,1,1),null,FeeStatus.NGUNG_AP_DUNG)).rows().size());
        assertTrue(dao.preview(new Filter(DAY,FeeKind.DONG_GOP,FeeStatus.NGUNG_AP_DUNG)).rows().isEmpty());
    }
    @Test void missingVoluntaryUnicodeAndExactLargeDecimalNeverFallback() throws Exception {
        var snapshot=dao.preview(all(DAY));
        for(var code:List.of("CAT021_MISS",LONG_CODE)){var row=find(snapshot,code);assertEquals(PriceState.CHUA_CO_GIA,row.tinhTrangGia());assertNull(row.donGiaHieuLuc());assertNull(row.ngayApDungGia());}
        var voluntary=find(snapshot,"CAT021_VOL");assertEquals(PriceState.KHONG_AP_DUNG,voluntary.tinhTrangGia());assertNull(voluntary.donGiaHieuLuc());assertNull(voluntary.ngayApDungGia());
        assertEquals(" \t=SUM(1,2)\n\"Phí 😀\"",find(snapshot,"CAT021_B").tenKhoanThu());
        assertEquals("12345678901234567.89",find(snapshot,"CAT021_B").donGiaHieuLuc().toPlainString());
    }
    @Test void selectionAndAllBusinessTablesRemainUnchanged() throws Exception {
        var before=database();var snapshot=dao.preview(all(DAY));
        assertEquals(List.of("CAT021_A","CAT021_B"),dao.selectedIfUnchanged(snapshot,List.of("CAT021_B","CAT021_A","CAT021_A")).stream().map(Row::maKhoanThu).toList());
        assertThrows(SelectionNotFoundException.class,()->dao.selectedIfUnchanged(snapshot,List.of("CAT021_A","MISSING")));
        assertEquals(before,database()); // Includes actual billing/receipt schema, not just catalog tables.
    }
    @Test void changedPriceOrMetadataRequiresRepreviewAndDeletedSelectionIsNotFound() throws Exception {
        var snapshot=dao.preview(all(DAY));sql("UPDATE fee_rates SET don_gia=21.21 WHERE ma_loai_thu=? AND ngay_ap_dung=?","CAT021_A",DAY);
        assertThrows(FeeCatalogRepository.StaleCatalogException.class,()->dao.selectedIfUnchanged(snapshot,List.of("CAT021_A")));
        final var prior=dao.preview(all(DAY));sql("UPDATE fee_types SET ten_loai_thu='Tên mới' WHERE ma_loai_thu=?","CAT021_A");
        assertThrows(FeeCatalogRepository.StaleCatalogException.class,()->dao.selectedIfUnchanged(prior,List.of("CAT021_A")));
        final var latest=dao.preview(all(DAY));sql("DELETE FROM fee_types WHERE ma_loai_thu=?",LONG_CODE);
        assertThrows(SelectionNotFoundException.class,()->dao.selectedIfUnchanged(latest,List.of(LONG_CODE)));
    }
    @Test void singleQuerySnapshotSurvivesConcurrentCategoryAndRateCommit() throws Exception {
        var changed=new AtomicBoolean();
        FeeCatalogDAO concurrent=new FeeCatalogDAO(()->{
            var c=db.getConnection();
            return (Connection)Proxy.newProxyInstance(getClass().getClassLoader(),new Class<?>[]{Connection.class},(p,m,a)->{
                try{
                    var value=m.invoke(c,a);
                    if(m.getName().equals("prepareStatement")){
                        var statement=(PreparedStatement)value;
                        return Proxy.newProxyInstance(getClass().getClassLoader(),new Class<?>[]{PreparedStatement.class},(sp,sm,sa)->{
                            try{
                                var result=sm.invoke(statement,sa);
                                if(sm.getName().equals("executeQuery")&&changed.compareAndSet(false,true)){
                                    assertTrue(c.isReadOnly());assertFalse(c.getAutoCommit());assertEquals(Connection.TRANSACTION_REPEATABLE_READ,c.getTransactionIsolation());
                                    try(var other=db.getConnection()){
                                        other.setAutoCommit(false);try(var update=other.createStatement()){
                                            update.executeUpdate("UPDATE fee_types SET ten_loai_thu='Concurrent change' WHERE ma_loai_thu='CAT021_A'");
                                            update.executeUpdate("UPDATE fee_rates SET don_gia=77.77 WHERE ma_loai_thu='CAT021_A' AND ngay_ap_dung='2026-12-14'");
                                        }other.commit();
                                    }
                                }return result;
                            }catch(InvocationTargetException e){throw e.getCause();}
                        });
                    }return value;
                }catch(InvocationTargetException e){throw e.getCause();}
            });
        });
        var snapshot=concurrent.preview(all(DAY));assertTrue(changed.get());
        assertEquals("Phí thử CAT021_A",find(snapshot,"CAT021_A").tenKhoanThu());assertEquals(new BigDecimal("20.20"),find(snapshot,"CAT021_A").donGiaHieuLuc());
        assertThrows(FeeCatalogRepository.StaleCatalogException.class,()->dao.selectedIfUnchanged(snapshot,List.of("CAT021_A")));
    }
}
