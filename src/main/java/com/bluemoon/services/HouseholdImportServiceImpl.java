package com.bluemoon.services;

import com.bluemoon.dao.DuplicateRecordException;
import com.bluemoon.dao.HouseholdBulkRepository;
import com.bluemoon.models.Apartment;
import com.bluemoon.models.ApartmentStatus;
import com.bluemoon.models.Household;
import com.bluemoon.models.HouseholdImportResult;
import com.bluemoon.models.HouseholdImportResult.Status;
import com.bluemoon.models.HouseholdImportRowError;
import com.bluemoon.models.HouseholdProfile;
import com.bluemoon.models.Permission;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.DateUtil;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.SQLException;
import java.time.Clock;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Apache POI (.xlsx) bulk household importer.
 * Reuses US-001 business validation rules, enforces ADMIN ({@link Permission#HOUSEHOLD_CREATE})
 * before any file/DB I/O, and persists all rows in one all-or-nothing transaction.
 */
public final class HouseholdImportServiceImpl implements HouseholdImportService {

    public static final List<String> EXPECTED_HEADERS = List.of(
            "so_can_ho", "tang", "dien_tich", "ma_ho", "ngay_nhan_nha", "trang_thai");
    public static final int MAX_ROWS = 500;

    private static final Pattern SO_CAN_HO = Pattern.compile("P\\d{4}");
    private static final Pattern INTEGER = Pattern.compile("\\d{1,9}");
    private static final Pattern DECIMAL = Pattern.compile("\\d{1,6}(\\.\\d{1,2})?");
    private static final int MA_HO_MAX = 20;

    private final HouseholdBulkRepository repository;
    private final AuthorizationService authorization;
    private final Clock clock;

    public HouseholdImportServiceImpl(HouseholdBulkRepository repository) {
        this(repository, new RoleBasedAuthorizationService(null), Clock.systemDefaultZone());
    }

    public HouseholdImportServiceImpl(HouseholdBulkRepository repository,
                                      AuthorizationService authorization,
                                      Clock clock) {
        this.repository = Objects.requireNonNull(repository, "repository");
        this.authorization = Objects.requireNonNull(authorization, "authorization");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    @Override
    public HouseholdImportResult importFromExcel(Path xlsxFile) {
        authorization.requirePermission(Permission.HOUSEHOLD_CREATE);
        if (xlsxFile == null || !Files.isRegularFile(xlsxFile)) {
            return HouseholdImportResult.failure(Status.FILE_ERROR, 0,
                    "Tệp Excel không tồn tại hoặc không hợp lệ.",
                    List.of(new HouseholdImportRowError(0, "file", "Không tìm thấy tệp .xlsx.")));
        }

        List<HouseholdProfile> profiles = new ArrayList<>();
        List<HouseholdImportRowError> validationErrors = new ArrayList<>();
        List<HouseholdImportRowError> duplicateErrors = new ArrayList<>();
        Map<String, Integer> seenApartments = new HashMap<>();
        Map<String, Integer> seenHouseholds = new HashMap<>();
        int dataRows = 0;

        try (InputStream in = Files.newInputStream(xlsxFile);
             Workbook workbook = new XSSFWorkbook(in)) {
            if (workbook.getNumberOfSheets() == 0) {
                return HouseholdImportResult.failure(Status.FILE_ERROR, 0,
                        "Tệp Excel không có sheet dữ liệu.",
                        List.of(new HouseholdImportRowError(0, "file", "Workbook rỗng.")));
            }
            Sheet sheet = workbook.getSheetAt(0);
            Row headerRow = sheet.getRow(0);
            if (!matchesHeader(headerRow)) {
                return HouseholdImportResult.failure(Status.FILE_ERROR, 0,
                        "Tiêu đề cột không đúng mẫu quy định: " + String.join(", ", EXPECTED_HEADERS),
                        List.of(new HouseholdImportRowError(1, "header", "Sai tiêu đề cột.")));
            }

            DataFormatter formatter = new DataFormatter(Locale.US);
            LocalDate today = LocalDate.now(clock);
            int lastRow = sheet.getLastRowNum();

            for (int r = 1; r <= lastRow; r++) {
                Row row = sheet.getRow(r);
                if (isBlankRow(row, formatter)) {
                    continue;
                }
                dataRows++;
                int excelRow = r + 1;
                if (dataRows > MAX_ROWS) {
                    return HouseholdImportResult.failure(Status.VALIDATION_ERROR, dataRows,
                            "Vượt quá giới hạn tối đa " + MAX_ROWS + " dòng mỗi lần nhập.",
                            List.of(new HouseholdImportRowError(excelRow, "file", "Quá số dòng cho phép.")));
                }

                String soCanHo = cellText(row.getCell(0), formatter);
                String tangRaw = cellText(row.getCell(1), formatter);
                String dienTichRaw = cellText(row.getCell(2), formatter);
                String maHo = cellText(row.getCell(3), formatter);
                String ngayRaw = dateText(row.getCell(4), formatter);
                String statusRaw = cellText(row.getCell(5), formatter);

                int beforeErrors = validationErrors.size();

                if (!SO_CAN_HO.matcher(soCanHo).matches()) {
                    validationErrors.add(new HouseholdImportRowError(excelRow, "so_can_ho", HouseholdServiceImpl.MSG_SO_CAN_HO));
                }
                int tang = -1;
                if (!INTEGER.matcher(tangRaw).matches()) {
                    validationErrors.add(new HouseholdImportRowError(excelRow, "tang", HouseholdServiceImpl.MSG_TANG));
                } else {
                    tang = Integer.parseInt(tangRaw);
                    if (tang < 1 || tang > 30) {
                        validationErrors.add(new HouseholdImportRowError(excelRow, "tang", HouseholdServiceImpl.MSG_TANG));
                    }
                }
                BigDecimal dienTich = null;
                if (!DECIMAL.matcher(dienTichRaw).matches()) {
                    validationErrors.add(new HouseholdImportRowError(excelRow, "dien_tich", HouseholdServiceImpl.MSG_DIEN_TICH));
                } else {
                    dienTich = new BigDecimal(dienTichRaw);
                    if (dienTich.signum() <= 0) {
                        validationErrors.add(new HouseholdImportRowError(excelRow, "dien_tich", HouseholdServiceImpl.MSG_DIEN_TICH));
                    }
                }
                if (maHo.isEmpty() || maHo.length() > MA_HO_MAX) {
                    validationErrors.add(new HouseholdImportRowError(excelRow, "ma_ho", HouseholdServiceImpl.MSG_MA_HO));
                }
                LocalDate ngayNhanNha = null;
                try {
                    ngayNhanNha = LocalDate.parse(ngayRaw);
                    if (ngayNhanNha.isAfter(today)) {
                        validationErrors.add(new HouseholdImportRowError(excelRow, "ngay_nhan_nha", HouseholdServiceImpl.MSG_NGAY_FUTURE));
                    }
                } catch (DateTimeParseException ex) {
                    validationErrors.add(new HouseholdImportRowError(excelRow, "ngay_nhan_nha", HouseholdServiceImpl.MSG_NGAY_FORMAT));
                }
                ApartmentStatus trangThai = null;
                try {
                    trangThai = ApartmentStatus.valueOf(statusRaw.toUpperCase(Locale.ROOT));
                } catch (IllegalArgumentException ex) {
                    validationErrors.add(new HouseholdImportRowError(excelRow, "trang_thai", HouseholdServiceImpl.MSG_TRANG_THAI));
                }

                if (!soCanHo.isEmpty()) {
                    Integer prev = seenApartments.putIfAbsent(soCanHo, excelRow);
                    if (prev != null) {
                        duplicateErrors.add(new HouseholdImportRowError(excelRow, "so_can_ho",
                                "Trùng số căn hộ với dòng " + prev + ": " + soCanHo));
                    }
                }
                if (!maHo.isEmpty()) {
                    Integer prev = seenHouseholds.putIfAbsent(maHo, excelRow);
                    if (prev != null) {
                        duplicateErrors.add(new HouseholdImportRowError(excelRow, "ma_ho",
                                "Trùng mã hộ khẩu với dòng " + prev + ": " + maHo));
                    }
                }

                if (validationErrors.size() == beforeErrors && duplicateErrors.isEmpty()) {
                    profiles.add(new HouseholdProfile(
                            new Apartment(soCanHo, tang, dienTich, trangThai),
                            new Household(maHo, soCanHo, ngayNhanNha)));
                }
            }
        } catch (IOException | RuntimeException ex) {
            return HouseholdImportResult.failure(Status.FILE_ERROR, dataRows,
                    "Không thể đọc tệp Excel (.xlsx).",
                    List.of(new HouseholdImportRowError(0, "file", "Tệp không phải định dạng .xlsx hợp lệ.")));
        }

        if (dataRows == 0) {
            return HouseholdImportResult.failure(Status.VALIDATION_ERROR, 0,
                    "Tệp Excel không có dòng dữ liệu nào.",
                    List.of(new HouseholdImportRowError(0, "file", "Không có dữ liệu để nhập.")));
        }
        if (!validationErrors.isEmpty()) {
            List<HouseholdImportRowError> all = new ArrayList<>(validationErrors);
            all.addAll(duplicateErrors);
            return HouseholdImportResult.failure(Status.VALIDATION_ERROR, dataRows,
                    "Phát hiện dữ liệu không hợp lệ. Đã hủy toàn bộ giao dịch nhập.", all);
        }
        if (!duplicateErrors.isEmpty()) {
            return HouseholdImportResult.failure(Status.DUPLICATE_ERROR, dataRows,
                    "Phát hiện dữ liệu trùng lặp trong tệp Excel. Đã hủy toàn bộ giao dịch nhập.", duplicateErrors);
        }

        try {
            repository.insertAll(profiles);
            return HouseholdImportResult.success(profiles.size());
        } catch (DuplicateRecordException dup) {
            String fieldName = dup.field().name().toLowerCase(Locale.ROOT);
            return HouseholdImportResult.failure(Status.DUPLICATE_ERROR, dataRows,
                    "Dữ liệu bị trùng với bản ghi đã có trên hệ thống. Đã hoàn tác toàn bộ giao dịch.",
                    List.of(new HouseholdImportRowError(0, fieldName, "Trùng dữ liệu trong cơ sở dữ liệu (" + fieldName + ").")));
        } catch (SQLException | RuntimeException ex) {
            return HouseholdImportResult.failure(Status.SYSTEM_ERROR, dataRows,
                    "Lỗi hệ thống khi lưu dữ liệu. Đã hoàn tác toàn bộ giao dịch.",
                    List.of(new HouseholdImportRowError(0, "system", "Giao dịch đã được hoàn tác.")));
        }
    }

    /** Generates a clean sample .xlsx template matching the canonical import contract. */
    public static void writeTemplate(Path target) throws IOException {
        Objects.requireNonNull(target, "target");
        if (target.getParent() != null) {
            Files.createDirectories(target.getParent());
        }
        try (Workbook wb = new XSSFWorkbook()) {
            Sheet sheet = wb.createSheet("Households");
            Row header = sheet.createRow(0);
            for (int i = 0; i < EXPECTED_HEADERS.size(); i++) {
                header.createCell(i).setCellValue(EXPECTED_HEADERS.get(i));
            }
            Row sample1 = sheet.createRow(1);
            sample1.createCell(0).setCellValue("P1201");
            sample1.createCell(1).setCellValue(12);
            sample1.createCell(2).setCellValue(85.5);
            sample1.createCell(3).setCellValue("HK1201");
            sample1.createCell(4).setCellValue("2025-01-15");
            sample1.createCell(5).setCellValue("DANG_O");

            Row sample2 = sheet.createRow(2);
            sample2.createCell(0).setCellValue("P1202");
            sample2.createCell(1).setCellValue(12);
            sample2.createCell(2).setCellValue(72.0);
            sample2.createCell(3).setCellValue("HK1202");
            sample2.createCell(4).setCellValue("2025-03-01");
            sample2.createCell(5).setCellValue("CHO_THUE");

            try (OutputStream out = Files.newOutputStream(target)) {
                wb.write(out);
            }
        }
    }

    private static boolean matchesHeader(Row row) {
        if (row == null) {
            return false;
        }
        DataFormatter fmt = new DataFormatter(Locale.US);
        for (int i = 0; i < EXPECTED_HEADERS.size(); i++) {
            String actual = cellText(row.getCell(i), fmt).toLowerCase(Locale.ROOT);
            if (!EXPECTED_HEADERS.get(i).equals(actual)) {
                return false;
            }
        }
        return true;
    }

    private static boolean isBlankRow(Row row, DataFormatter fmt) {
        if (row == null) {
            return true;
        }
        for (int i = 0; i < EXPECTED_HEADERS.size(); i++) {
            if (!cellText(row.getCell(i), fmt).isEmpty()) {
                return false;
            }
        }
        return true;
    }

    private static String cellText(Cell cell, DataFormatter fmt) {
        if (cell == null || cell.getCellType() == CellType.BLANK) {
            return "";
        }
        return fmt.formatCellValue(cell).trim();
    }

    private static String dateText(Cell cell, DataFormatter fmt) {
        if (cell == null || cell.getCellType() == CellType.BLANK) {
            return "";
        }
        if (cell.getCellType() == CellType.NUMERIC && DateUtil.isCellDateFormatted(cell)) {
            return cell.getLocalDateTimeCellValue().toLocalDate().toString();
        }
        return fmt.formatCellValue(cell).trim();
    }
}
