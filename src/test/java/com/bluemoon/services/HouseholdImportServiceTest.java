package com.bluemoon.services;

import com.bluemoon.dao.DuplicateRecordException;
import com.bluemoon.dao.HouseholdBulkRepository;
import com.bluemoon.models.Account;
import com.bluemoon.models.ApartmentStatus;
import com.bluemoon.models.HouseholdImportResult;
import com.bluemoon.models.HouseholdProfile;
import com.bluemoon.models.Role;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class HouseholdImportServiceTest {

    private static final Clock FIXED_CLOCK = Clock.fixed(Instant.parse("2026-06-01T00:00:00Z"), ZoneOffset.UTC);

    @TempDir
    Path tempDir;

    @AfterEach
    void clearSession() {
        SessionContext.clear();
    }

    @Test
    void adminImportsValidExcelTemplateAtomically() throws IOException {
        SessionContext.setCurrentUser(new Account(1L, "admin", "Admin", Role.ADMIN));
        Path template = tempDir.resolve("valid.xlsx");
        HouseholdImportServiceImpl.writeTemplate(template);

        var repo = new InMemoryBulkRepo();
        var service = new HouseholdImportServiceImpl(repo, new RoleBasedAuthorizationService(null), FIXED_CLOCK);

        HouseholdImportResult res = service.importFromExcel(template);
        assertTrue(res.isSuccess());
        assertEquals(2, res.importedCount());
        assertEquals(2, res.totalRows());
        assertTrue(res.errors().isEmpty());
        assertEquals(2, repo.committed.size());
        assertEquals("P1201", repo.committed.get(0).soCanHo());
        assertEquals(ApartmentStatus.CHO_THUE, repo.committed.get(1).trangThai());
    }

    @Test
    void invalidRowsRejectEntireBatchWithZeroPersisted() throws IOException {
        SessionContext.setCurrentUser(new Account(1L, "admin", "Admin", Role.ADMIN));
        Path file = writeWorkbook("invalid.xlsx", List.of(
                new Object[]{"P1201", 12, 85.5, "HK1201", "2025-01-15", "DANG_O"},
                new Object[]{"BAD1", 99, -5.0, "", "2027-01-01", "INVALID"}
        ));

        var repo = new InMemoryBulkRepo();
        var service = new HouseholdImportServiceImpl(repo, new RoleBasedAuthorizationService(null), FIXED_CLOCK);

        HouseholdImportResult res = service.importFromExcel(file);
        assertEquals(HouseholdImportResult.Status.VALIDATION_ERROR, res.status());
        assertEquals(0, res.importedCount());
        assertEquals(2, res.totalRows());
        assertEquals(6, res.errors().size());
        assertTrue(res.errors().stream().allMatch(e -> e.rowNumber() == 3));
        assertTrue(repo.committed.isEmpty());
        assertEquals(0, repo.calls);
    }

    @Test
    void inFileDuplicatesRejectEntireBatch() throws IOException {
        SessionContext.setCurrentUser(new Account(1L, "admin", "Admin", Role.ADMIN));
        Path file = writeWorkbook("dup.xlsx", List.of(
                new Object[]{"P1201", 12, 85.5, "HK1201", "2025-01-15", "DANG_O"},
                new Object[]{"P1201", 12, 70.0, "HK1202", "2025-02-01", "CAN_HO_TRONG"}
        ));

        var repo = new InMemoryBulkRepo();
        var service = new HouseholdImportServiceImpl(repo, new RoleBasedAuthorizationService(null), FIXED_CLOCK);

        HouseholdImportResult res = service.importFromExcel(file);
        assertEquals(HouseholdImportResult.Status.DUPLICATE_ERROR, res.status());
        assertEquals(0, res.importedCount());
        assertEquals(1, res.errors().size());
        assertEquals(3, res.errors().get(0).rowNumber());
        assertEquals("so_can_ho", res.errors().get(0).field());
        assertTrue(repo.committed.isEmpty());
    }

    @Test
    void dbDuplicateTriggersAllOrNothingRollback() throws IOException {
        SessionContext.setCurrentUser(new Account(1L, "admin", "Admin", Role.ADMIN));
        Path template = tempDir.resolve("dup_db.xlsx");
        HouseholdImportServiceImpl.writeTemplate(template);

        HouseholdBulkRepository failingRepo = profiles -> {
            throw new DuplicateRecordException(DuplicateRecordException.Field.SO_CAN_HO, new SQLException("Duplicate", "23000", 1062));
        };
        var service = new HouseholdImportServiceImpl(failingRepo, new RoleBasedAuthorizationService(null), FIXED_CLOCK);

        HouseholdImportResult res = service.importFromExcel(template);
        assertEquals(HouseholdImportResult.Status.DUPLICATE_ERROR, res.status());
        assertEquals(0, res.importedCount());
        assertEquals("so_can_ho", res.errors().get(0).field());
    }

    @Test
    void nonAdminAndUnauthenticatedDeniedBeforeAnyIo() {
        var repo = new InMemoryBulkRepo();
        var service = new HouseholdImportServiceImpl(repo, new RoleBasedAuthorizationService(null), FIXED_CLOCK);
        Path missing = tempDir.resolve("does-not-exist.xlsx");

        SessionContext.clear();
        assertThrows(AccessDeniedException.class, () -> service.importFromExcel(missing));

        SessionContext.setCurrentUser(new Account(2L, "acc", "Accountant", Role.ACCOUNTANT));
        assertThrows(AccessDeniedException.class, () -> service.importFromExcel(missing));

        SessionContext.setCurrentUser(new Account(3L, "res", "Resident", Role.RESIDENT));
        assertThrows(AccessDeniedException.class, () -> service.importFromExcel(missing));
        assertEquals(0, repo.calls);
    }

    @Test
    void corruptOrMissingFileReturnsFileError() throws IOException {
        SessionContext.setCurrentUser(new Account(1L, "admin", "Admin", Role.ADMIN));
        Path bad = tempDir.resolve("corrupt.xlsx");
        Files.writeString(bad, "not-a-zip-xlsx");

        var service = new HouseholdImportServiceImpl(new InMemoryBulkRepo(), new RoleBasedAuthorizationService(null), FIXED_CLOCK);
        assertEquals(HouseholdImportResult.Status.FILE_ERROR, service.importFromExcel(bad).status());
        assertEquals(HouseholdImportResult.Status.FILE_ERROR, service.importFromExcel(tempDir.resolve("none.xlsx")).status());
    }

    private Path writeWorkbook(String name, List<Object[]> rows) throws IOException {
        Path path = tempDir.resolve(name);
        try (Workbook wb = new XSSFWorkbook()) {
            Sheet sheet = wb.createSheet("Households");
            Row header = sheet.createRow(0);
            for (int i = 0; i < HouseholdImportServiceImpl.EXPECTED_HEADERS.size(); i++) {
                header.createCell(i).setCellValue(HouseholdImportServiceImpl.EXPECTED_HEADERS.get(i));
            }
            for (int r = 0; r < rows.size(); r++) {
                Row row = sheet.createRow(r + 1);
                Object[] values = rows.get(r);
                for (int c = 0; c < values.length; c++) {
                    if (values[c] instanceof Number n) {
                        row.createCell(c).setCellValue(n.doubleValue());
                    } else {
                        row.createCell(c).setCellValue(String.valueOf(values[c]));
                    }
                }
            }
            try (OutputStream out = Files.newOutputStream(path)) {
                wb.write(out);
            }
        }
        return path;
    }

    private static final class InMemoryBulkRepo implements HouseholdBulkRepository {
        final List<HouseholdProfile> committed = new ArrayList<>();
        int calls = 0;

        @Override
        public void insertAll(List<HouseholdProfile> profiles) {
            calls++;
            committed.addAll(profiles);
        }
    }
}
