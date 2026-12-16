package com.bluemoon.dao;

import com.bluemoon.config.DatabaseConnection;
import com.bluemoon.models.*;
import com.bluemoon.models.FeeCatalog.*;
import java.sql.*;
import java.util.*;

/** US-021 read-only current category/effective-price query. No migration or billing changes. */
public final class FeeCatalogDAO implements FeeCatalogRepository {
    @FunctionalInterface public interface Connections { Connection open() throws SQLException; }
    private final Connections connections;
    private static final String QUERY = """
        SELECT f.ma_loai_thu, f.ten_loai_thu, f.loai_thu, f.phuong_thuc_tinh, f.trang_thai,
               r.don_gia, r.ngay_ap_dung
        FROM fee_types f LEFT JOIN fee_rates r
          ON r.ma_loai_thu=f.ma_loai_thu AND f.loai_thu='BAT_BUOC'
         AND r.ngay_ap_dung=(SELECT MAX(p.ngay_ap_dung) FROM fee_rates p
                            WHERE p.ma_loai_thu=f.ma_loai_thu AND p.ngay_ap_dung<=?)
        WHERE (? IS NULL OR f.loai_thu=?) AND (? IS NULL OR f.trang_thai=?)
        ORDER BY f.ma_loai_thu ASC LIMIT 1001
        """;
    public FeeCatalogDAO(DatabaseConnection connections) { this(Objects.requireNonNull(connections)::getConnection); }
    public FeeCatalogDAO(Connections connections) { this.connections=Objects.requireNonNull(connections); }
    @Override public Snapshot preview(Filter filter) throws SQLException {
        Objects.requireNonNull(filter);
        try (var c=connections.open()) {
            c.setTransactionIsolation(Connection.TRANSACTION_REPEATABLE_READ);
            c.setReadOnly(true); c.setAutoCommit(false);
            try (var query=c.prepareStatement(QUERY)) {
                query.setObject(1,filter.date());
                query.setString(2,filter.kind()==null?null:filter.kind().name());
                query.setString(3,filter.kind()==null?null:filter.kind().name());
                query.setString(4,filter.status()==null?null:filter.status().name());
                query.setString(5,filter.status()==null?null:filter.status().name());
                var result=new ArrayList<Row>();
                try (var rows=query.executeQuery()) {
                    while(rows.next()) {
                        if(result.size()==1000)throw new SQLException("Catalog row limit", "54000");
                        var kind=FeeKind.valueOf(rows.getString(3));
                        var amount=rows.getBigDecimal(6); var effective=rows.getObject(7,java.time.LocalDate.class);
                        var state=kind==FeeKind.DONG_GOP?PriceState.KHONG_AP_DUNG:amount==null?PriceState.CHUA_CO_GIA:PriceState.CO_GIA;
                        result.add(new Row(rows.getString(1),rows.getString(2),kind,ChargeMethod.valueOf(rows.getString(4)),
                                FeeStatus.valueOf(rows.getString(5)),filter.date(),amount,effective,state));
                    }
                }
                return new Snapshot(filter,result);
            } catch (IllegalArgumentException | NullPointerException invalid) {
                throw new SQLException("Invalid stored catalog data",invalid);
            } finally { c.rollback(); }
        }
    }
    @Override public List<Row> selectedIfUnchanged(Snapshot preview, Collection<String> codes) throws SQLException, StaleCatalogException {
        Objects.requireNonNull(preview);
        var selection=preview.select(codes); // Reject invalid/missing selection before opening JDBC.
        var current=preview(preview.filter());
        current.select(codes); // A deleted/out-of-filter selected code is NOT_FOUND, not a partial export.
        if (!current.equals(preview)) throw new StaleCatalogException();
        return selection; // The exact displayed rows, never a second independently assembled list/count.
    }
}
