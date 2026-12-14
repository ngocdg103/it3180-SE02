package com.bluemoon.models;

import java.math.*;
import java.time.*;
import java.util.*;

/** US-021 allowlisted projection. No default fee amount, free notes or resident data. */
public final class FeeCatalog {
    private FeeCatalog() { }
    public enum PriceState { CO_GIA, CHUA_CO_GIA, KHONG_AP_DUNG }
    /** Null kind/status means ALL; the date selects prices, never historical category metadata. */
    public record Filter(LocalDate date, FeeKind kind, FeeStatus status) {
        public Filter { FeeRate.requireDate(date); }
        public static Filter defaults(Clock clock) {
            return new Filter(LocalDate.now(clock.withZone(ZoneId.of("Asia/Bangkok"))), null, FeeStatus.DANG_AP_DUNG);
        }
        public static Filter parse(LocalDate date, String kind, String status) {
            return new Filter(date, "ALL".equals(kind)?null:FeeKind.valueOf(kind),
                    "ALL".equals(status)?null:FeeStatus.valueOf(status));
        }
    }
    public record Row(String maKhoanThu, String tenKhoanThu, FeeKind loai, ChargeMethod hinhThuc,
                      FeeStatus trangThaiHienTai, LocalDate ngayTraCuuGia, BigDecimal donGiaHieuLuc,
                      LocalDate ngayApDungGia, PriceState tinhTrangGia) {
        public Row {
            FeeRate.requireCode(maKhoanThu); FeeRate.requireDate(ngayTraCuuGia);
            Objects.requireNonNull(tenKhoanThu); Objects.requireNonNull(loai); Objects.requireNonNull(hinhThuc);
            Objects.requireNonNull(trangThaiHienTai); Objects.requireNonNull(tinhTrangGia);
            if (tenKhoanThu.isBlank() || tenKhoanThu.codePointCount(0,tenKhoanThu.length()) > 100)
                throw new IllegalArgumentException("Invalid category name");
            if ((loai == FeeKind.DONG_GOP) != (hinhThuc == ChargeMethod.TU_NGUYEN))
                throw new IllegalArgumentException("Invalid fee kind/method");
            if (tinhTrangGia == PriceState.CO_GIA) {
                if (loai != FeeKind.BAT_BUOC || donGiaHieuLuc == null || ngayApDungGia == null)
                    throw new IllegalArgumentException("Incomplete effective price");
                var rate = new FeeRate(null, maKhoanThu, donGiaHieuLuc, ngayApDungGia, null);
                donGiaHieuLuc = rate.donGia();
                if (ngayApDungGia.isAfter(ngayTraCuuGia)) throw new IllegalArgumentException("Future effective price");
            } else if (donGiaHieuLuc != null || ngayApDungGia != null
                    || (loai == FeeKind.DONG_GOP) != (tinhTrangGia == PriceState.KHONG_AP_DUNG)) {
                throw new IllegalArgumentException("Invalid missing/voluntary price marker");
            }
        }
    }
    public record Snapshot(Filter filter, List<Row> rows) {
        public Snapshot {
            Objects.requireNonNull(filter); rows = List.copyOf(rows);
            String previous = null;
            for (var row : rows) {
                if (previous != null && previous.compareTo(row.maKhoanThu()) >= 0)
                    throw new IllegalArgumentException("Rows must have distinct ascending codes");
                if (!filter.date().equals(row.ngayTraCuuGia()) || filter.kind()!=null && filter.kind()!=row.loai()
                        || filter.status()!=null && filter.status()!=row.trangThaiHienTai())
                    throw new IllegalArgumentException("Row outside filter");
                previous = row.maKhoanThu();
            }
        }
        /** Explicit selection only; reject the entire request if any code is missing/outside filter. */
        public List<Row> select(Collection<String> selectedCodes) {
            Objects.requireNonNull(selectedCodes);
            if (selectedCodes.isEmpty()) throw new IllegalArgumentException("Chọn ít nhất một mã phí.");
            var codes = new TreeSet<String>();
            for (var code : selectedCodes) { FeeRate.requireCode(code); codes.add(code); }
            var selected = rows.stream().filter(r -> codes.contains(r.maKhoanThu())).toList();
            if (selected.size()!=codes.size()) throw new SelectionNotFoundException();
            return selected;
        }
    }
    public record Metadata(String recipient, String purpose) {
        public Metadata {
            requireText(recipient,100,"recipient"); requireText(purpose,255,"purpose");
        }
        private static void requireText(String value,int limit,String field) {
            if (value==null || value.codePoints().allMatch(c->Character.isWhitespace(c)||Character.isSpaceChar(c)||c==0xFEFF)
                    || value.codePointCount(0,value.length())>limit)
                throw new IllegalArgumentException(field);
        }
    }
    public static final class SelectionNotFoundException extends IllegalArgumentException {
        public SelectionNotFoundException() { super("Selected code missing or outside filter"); }
    }
}
