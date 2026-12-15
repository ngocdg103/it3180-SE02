package com.bluemoon.services;

import com.bluemoon.models.*;
import com.bluemoon.models.FeeCatalog.*;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.*;
import org.apache.commons.csv.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class FeeCatalogCsvTest {
    static final LocalDate DAY=LocalDate.of(2026,12,14);
    static Row priced(String name){return new Row("A",name,FeeKind.BAT_BUOC,ChargeMethod.THEO_CAN_HO,FeeStatus.DANG_AP_DUNG,DAY,new BigDecimal("12345678901234567.89"),DAY,PriceState.CO_GIA);}
    @Test void goldenBytesUtf8NoBomCrLfNineColumnsAndExactMoney() throws Exception {
        var row=priced("Phí 😀, \"điện\"\r\nDòng 2");var bytes=FeeCatalogCsv.serialize(List.of(row));
        var expected=FeeCatalogCsv.HEADER+"\"A\",\"Phí 😀, \"\"điện\"\"\r\nDòng 2\",\"BAT_BUOC\",\"THEO_CAN_HO\",\"DANG_AP_DUNG\",\"2026-12-14\",\"12345678901234567.89\",\"2026-12-14\",\"CO_GIA\"\r\n";
        assertArrayEquals(expected.getBytes(StandardCharsets.UTF_8),bytes);assertNotEquals((byte)0xEF,bytes[0]);
        try(var parser=CSVParser.parse(new String(bytes,StandardCharsets.UTF_8),CSVFormat.RFC4180.withFirstRecordAsHeader())){
            assertEquals(List.of("maKhoanThu","tenKhoanThu","loai","hinhThuc","trangThaiHienTai","ngayTraCuuGia","donGiaHieuLuc","ngayApDungGia","tinhTrangGia"),parser.getHeaderNames());
            var records=parser.getRecords();assertEquals(1,records.size());assertEquals(9,records.get(0).size());assertEquals(row.tenKhoanThu(),records.get(0).get("tenKhoanThu"));assertEquals("12345678901234567.89",records.get(0).get("donGiaHieuLuc"));
        }
    }
    @Test void formulaPrefixesIncludingInvisibleCharactersAreProtectedWithoutSourceMutation() throws Exception {
        for(var prefix:List.of(""," ","\t","\r\n","\u00A0","\uFEFF"," \t\u00A0\uFEFF\u0001"))for(char formula:new char[]{'=','+','-','@'}){
            var original=prefix+formula+"SUM(1,2)";var row=priced(original);
            try(var parser=CSVParser.parse(new String(FeeCatalogCsv.serialize(List.of(row)),StandardCharsets.UTF_8),CSVFormat.RFC4180.withFirstRecordAsHeader())){
                assertEquals("'"+original,parser.getRecords().get(0).get("tenKhoanThu"));assertEquals(original,row.tenKhoanThu());
            }
        }
        assertEquals("Phí - thường",FeeCatalogCsv.protect("Phí - thường"));assertEquals("'safe",FeeCatalogCsv.protect("'safe"));
    }
    @Test void missingAndVoluntaryPricesAreEmptyNotZero() throws Exception {
        var missing=new Row("M","Chưa có giá",FeeKind.BAT_BUOC,ChargeMethod.THEO_CAN_HO,FeeStatus.DANG_AP_DUNG,DAY,null,null,PriceState.CHUA_CO_GIA);
        var voluntary=new Row("V","Đóng góp",FeeKind.DONG_GOP,ChargeMethod.TU_NGUYEN,FeeStatus.DANG_AP_DUNG,DAY,null,null,PriceState.KHONG_AP_DUNG);
        try(var parser=CSVParser.parse(new String(FeeCatalogCsv.serialize(List.of(missing,voluntary)),StandardCharsets.UTF_8),CSVFormat.RFC4180.withFirstRecordAsHeader())){
            var rows=parser.getRecords();for(var row:rows){assertEquals(9,row.size());assertEquals("",row.get("donGiaHieuLuc"));assertEquals("",row.get("ngayApDungGia"));}
            assertEquals("CHUA_CO_GIA",rows.get(0).get("tinhTrangGia"));assertEquals("KHONG_AP_DUNG",rows.get(1).get("tinhTrangGia"));
        }
    }
    @Test void malformedUnicodeIsRejectedRatherThanSilentlyReplaced(){
        assertThrows(IllegalStateException.class,()->FeeCatalogCsv.serialize(List.of(priced("Bad \uD800"))));
    }
}
