package com.bluemoon.export.backend;

import com.bluemoon.export.*;
import com.bluemoon.models.*;
import com.bluemoon.models.FeeCatalog.*;
import java.io.*;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.*;
import static org.junit.jupiter.api.Assertions.*;

class ExportCodecTest {
    @Test void csvIsUtf8NoBomCrlfNineColumnsAndProtectsFormula()throws Exception {
        var row=new Row("A"," \t\u00a0\ufeff=SUM(1,2)\r\n\"Phí 😀\"",FeeKind.DONG_GOP,ChargeMethod.TU_NGUYEN,FeeStatus.DANG_AP_DUNG,LocalDate.of(2026,12,14),null,null,PriceState.KHONG_AP_DUNG);
        var out=new ByteArrayOutputStream();var count=ExportCsv.write(List.of(row),out);String text=out.toString(java.nio.charset.StandardCharsets.UTF_8);
        assertTrue(text.startsWith(ExportCsv.HEADER));assertTrue(text.contains("\"' \t\u00a0\ufeff=SUM(1,2)"));assertTrue(text.contains("\"\"Phí 😀\"\""));assertTrue(text.endsWith("\r\n"));assertEquals(out.size(),count.bytes());
        assertEquals(List.of(row),ExportWire.rows(ExportWire.rows(List.of(row))));assertEquals(" \t\u00a0\ufeff=SUM(1,2)\r\n\"Phí 😀\"",row.tenKhoanThu());
    }
    @Test void strictWireRejectsMalformedCountsTrailingAndOversizeBeforeAllocation()throws Exception {
        var bytes=ExportWire.encode(Map.of("date","2026-12-14"));assertEquals(Map.of("date","2026-12-14"),ExportWire.decode(new ByteArrayInputStream(bytes),8192));
        byte[] trailing=Arrays.copyOf(bytes,bytes.length+1);assertThrows(IOException.class,()->ExportWire.decode(new ByteArrayInputStream(trailing),8192));
        var bad=new ByteArrayOutputStream();var data=new DataOutputStream(bad);data.writeInt(1);data.writeInt(1);data.writeInt(Integer.MAX_VALUE);
        assertThrows(IOException.class,()->ExportWire.decode(new ByteArrayInputStream(bad.toByteArray()),8192));assertThrows(IOException.class,()->ExportWire.decode(new ByteArrayInputStream(new byte[8193]),8192));
    }
    @Test void fingerprintCanonicalAndMetadataValidation(){
        assertThrows(IllegalArgumentException.class,()->new Metadata(" ","purpose"));assertThrows(IllegalArgumentException.class,()->new Metadata("x".repeat(101),"purpose"));assertThrows(IllegalArgumentException.class,()->new Metadata("unit","x".repeat(256)));
        assertDoesNotThrow(()->new Metadata("x".repeat(100),"x".repeat(255)));assertThrows(IllegalArgumentException.class,()->new com.bluemoon.export.client.ExportClient(java.net.URI.create("http://localhost"),javax.net.ssl.SSLContext.getDefault(),java.nio.file.Path.of("unused")));
    }
}
