package com.bluemoon.dao;

import com.bluemoon.models.*;
import com.bluemoon.models.FeeCatalog.*;
import com.bluemoon.views.FeeCatalogGateway.*;
import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class FeeCatalogTest {
    static final LocalDate DAY=LocalDate.of(2026,12,14);
    static Row row(String code){return new Row(code,"Phí 😀, \"điện\"\n=1+1",FeeKind.BAT_BUOC,ChargeMethod.THEO_CAN_HO,FeeStatus.DANG_AP_DUNG,DAY,new BigDecimal("12.30"),DAY,PriceState.CO_GIA);}
    @Test void defaultsAndStrictFilterValidation(){
        var clock=Clock.fixed(Instant.parse("2026-12-13T18:00:00Z"),ZoneOffset.UTC);
        assertEquals(new Filter(DAY,null,FeeStatus.DANG_AP_DUNG),Filter.defaults(clock));
        assertEquals(new Filter(DAY,null,null),Filter.parse(DAY,"ALL","ALL"));
        assertThrows(IllegalArgumentException.class,()->Filter.parse(DAY,"ALL OR 1=1","ALL"));
        assertThrows(IllegalArgumentException.class,()->new Filter(LocalDate.of(999,12,31),null,null));
        assertThrows(IllegalArgumentException.class,()->new Filter(LocalDate.of(10000,1,1),null,null));
        assertThrows(NullPointerException.class,()->new Filter(null,null,null));
    }
    @Test void explicitSelectionDeduplicatesSortsAndRejectsWholeInvalidRequest(){
        var filter=new Filter(DAY,null,null);var rows=new ArrayList<>(List.of(row("A"),row("B")));var snapshot=new Snapshot(filter,rows);rows.clear();
        assertEquals(List.of(row("A"),row("B")),snapshot.select(List.of("B","A","A")));
        assertThrows(IllegalArgumentException.class,()->snapshot.select(List.of()));
        assertThrows(SelectionNotFoundException.class,()->snapshot.select(List.of("A","C")));
        assertThrows(IllegalArgumentException.class,()->snapshot.select(List.of("A' OR 1=1")));
        assertThrows(IllegalArgumentException.class,()->row("A".repeat(21)));
        assertEquals("A".repeat(20),row("A".repeat(20)).maKhoanThu());
        assertThrows(IllegalArgumentException.class,()->new Snapshot(filter,List.of(row("B"),row("A"))));
        assertThrows(UnsupportedOperationException.class,()->snapshot.rows().clear());
    }
    @Test void metadataCountsUnicodeCodepointsRatherThanUtf16Units(){
        assertDoesNotThrow(()->new Metadata("😀".repeat(100),"界".repeat(255)));
        assertThrows(IllegalArgumentException.class,()->new Metadata("😀".repeat(101),"purpose"));
        assertThrows(IllegalArgumentException.class,()->new Metadata("tax","界".repeat(256)));
        assertThrows(IllegalArgumentException.class,()->new Metadata(" \t\n","purpose"));
        assertThrows(IllegalArgumentException.class,()->new Metadata("\u00A0\uFEFF","purpose"));
        assertThrows(IllegalArgumentException.class,()->new Metadata("tax"," "));
    }
    @Test void invalidSelectionNeverOpensJdbcAndPortNeverAcceptsFailureData() throws Exception {
        var opens=new AtomicInteger();var dao=new FeeCatalogDAO(()->{opens.incrementAndGet();throw new AssertionError("JDBC must not be called");});
        var snapshot=new Snapshot(new Filter(DAY,null,null),List.of(row("A")));
        assertThrows(SelectionNotFoundException.class,()->dao.selectedIfUnchanged(snapshot,List.of("B")));
        assertThrows(IllegalArgumentException.class,()->dao.selectedIfUnchanged(snapshot,List.of()));assertEquals(0,opens.get());
        assertThrows(IllegalArgumentException.class,()->new Result<>(Outcome.DENIED,snapshot));
        assertThrows(IllegalArgumentException.class,()->new Result<Snapshot>(Outcome.SUCCESS,null));
        var request=new ExportRequest(UUID.randomUUID(),List.of("B","A","A"),new Metadata("tax","catalog"),Path.of("catalog.csv"));
        assertEquals(List.of("A","B"),request.codes());
    }
    @Test void priceMarkersAndExactDecimalsCannotInventAZeroPrice(){
        assertThrows(IllegalArgumentException.class,()->new Row("A","Fee",FeeKind.BAT_BUOC,ChargeMethod.THEO_CAN_HO,FeeStatus.DANG_AP_DUNG,DAY,BigDecimal.ZERO,DAY,PriceState.CO_GIA));
        assertThrows(IllegalArgumentException.class,()->new Row("A","Fee",FeeKind.BAT_BUOC,ChargeMethod.THEO_CAN_HO,FeeStatus.DANG_AP_DUNG,DAY,null,null,PriceState.KHONG_AP_DUNG));
        assertThrows(IllegalArgumentException.class,()->new Row("A","Fee",FeeKind.BAT_BUOC,ChargeMethod.THEO_CAN_HO,FeeStatus.DANG_AP_DUNG,DAY,new BigDecimal("1.001"),DAY,PriceState.CO_GIA));
        assertThrows(IllegalArgumentException.class,()->new Row("A","Fee",FeeKind.BAT_BUOC,ChargeMethod.THEO_CAN_HO,FeeStatus.DANG_AP_DUNG,DAY,new BigDecimal("1.00"),DAY.plusDays(1),PriceState.CO_GIA));
    }
}
