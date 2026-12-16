package com.bluemoon.services;

import com.bluemoon.models.*;
import java.math.BigDecimal;
import java.sql.SQLException;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import static com.bluemoon.services.ContributionReportService.*;
import static org.junit.jupiter.api.Assertions.*;

class ContributionReportServiceTest {
    private static final LocalDate DAY = LocalDate.of(2026, 12, 16);
    private static final ContributionCampaign CAMPAIGN = new ContributionCampaign("C_A", "Test", DAY.withDayOfMonth(1), DAY.withDayOfMonth(31));
    private static final Filter ALL = new Filter("C_A", null, null, null);
    private static Account account(Role role) { return new Account(10, "test", "Test", role); }
    private static com.bluemoon.dao.ContributionReportRepository.DetailRow row(String household, String amount) {
        return new com.bluemoon.dao.ContributionReportRepository.DetailRow(UUID.randomUUID(), "C_A", household, DAY, new BigDecimal(amount));
    }
    private static ContributionReportServiceImpl service(Repository repository) {
        return new ContributionReportServiceImpl(repository, new RoleBasedAuthorizationService(null),
                Clock.fixed(Instant.parse("2026-12-16T10:00:00Z"), ZoneOffset.UTC));
    }
    private static Snapshot snapshot(Filter f, List<com.bluemoon.dao.ContributionReportRepository.DetailRow> rows) {
        return new Snapshot(CAMPAIGN, rows, f.from() == null ? CAMPAIGN.startsOn() : f.from(),
                f.to() == null ? CAMPAIGN.endsOn() : f.to(), f.householdCode(), Instant.parse("2026-12-16T03:00:00Z"));
    }
    @AfterEach void clear() { SessionContext.clear(); }

    @Test void rolesAndNoSessionAreCheckedBeforeRepository() {
        AtomicInteger calls = new AtomicInteger();
        var service = service(f -> { calls.incrementAndGet(); return snapshot(f, List.of()); });
        assertEquals(Outcome.DENIED, service.summarizeCampaign(null).outcome());
        SessionContext.setCurrentUser(account(Role.RESIDENT));
        assertEquals(Outcome.DENIED, service.summarizeCampaign(ALL).outcome());
        assertEquals(0, calls.get());
        for (Role role : List.of(Role.ADMIN, Role.ACCOUNTANT)) {
            SessionContext.setCurrentUser(account(role));
            assertEquals(Outcome.SUCCESS, service.summarizeCampaign(ALL).outcome());
        }
        assertEquals(2, calls.get());
    }

    @Test void invalidFiltersNeverReachDao() {
        SessionContext.setCurrentUser(account(Role.ADMIN));
        var service = service(f -> { fail("DAO called for invalid filter"); return null; });
        var invalid = new ArrayList<Filter>();
        invalid.add(null);
        for (String code : Arrays.asList(null, "", " C_A", "C_A ", "x".repeat(21), "x';--"))
            invalid.add(new Filter(code, null, null, null));
        invalid.add(new Filter("C_A", DAY, null, null));
        invalid.add(new Filter("C_A", null, DAY, null));
        invalid.add(new Filter("C_A", DAY, DAY.minusDays(1), null));
        invalid.add(new Filter("C_A", DAY, DAY.plusDays(1), null));
        invalid.add(new Filter("C_A", LocalDate.of(999, 1, 1), DAY, null));
        for (String household : List.of("", " ", " H1", "H1 ", "x".repeat(21)))
            invalid.add(new Filter("C_A", null, null, household));
        for (Filter filter : invalid) {
            var result = service.summarizeCampaign(filter);
            assertEquals(Outcome.VALIDATION_ERROR, result.outcome());
            assertNull(result.report());
        }
    }

    @Test void oneSnapshotProducesExactTotalsGroupsAndImmutableDetails() {
        SessionContext.setCurrentUser(account(Role.ACCOUNTANT));
        AtomicInteger calls = new AtomicInteger();
        var rows = new ArrayList<>(List.of(row("H1", "100000"), row("H1", "250000"), row("H2", "50000")));
        var result = service(f -> { assertEquals(ALL, f); calls.incrementAndGet(); return snapshot(f, rows); })
                .summarizeCampaign(ALL);
        rows.clear();
        assertEquals(Outcome.SUCCESS, result.outcome());
        assertEquals(new BigDecimal("400000"), result.report().total());
        assertEquals(3, result.report().count());
        assertEquals(new Group(2, new BigDecimal("350000")), result.report().households().get("H1"));
        assertEquals(2, result.report().households().size());
        assertEquals(1, calls.get());
        assertThrows(UnsupportedOperationException.class, () -> result.report().details().clear());
        assertThrows(UnsupportedOperationException.class, () -> result.report().households().clear());
    }

    @Test void aggregateIsNotLimitedToRowPrecision() {
        SessionContext.setCurrentUser(account(Role.ADMIN));
        var result = service(f -> snapshot(f, List.of(row("H1", "9999999999999999999"), row("H1", "1"))))
                .summarizeCampaign(ALL);
        assertEquals(new BigDecimal("10000000000000000000"), result.report().total());
    }

    @Test void verifiedEmptyIsSuccessButMissingReconciliationIsIncompleteEvenWithUnmatchedHousehold() {
        SessionContext.setCurrentUser(account(Role.ADMIN));
        Filter h3 = new Filter("C_A", null, null, "H3");
        var empty = service(f -> snapshot(f, List.of())).summarizeCampaign(h3);
        assertEquals(Outcome.SUCCESS, empty.outcome());
        assertEquals(BigDecimal.ZERO, empty.report().total());
        assertEquals(0, empty.report().count());
        assertTrue(empty.report().households().isEmpty());
        var missing = service(f -> { throw new SourceException(SourceFailure.INCOMPLETE_DATA); }).summarizeCampaign(h3);
        assertEquals(Outcome.INCOMPLETE_DATA, missing.outcome());
        assertNull(missing.report());
    }

    @Test void typedFailuresAndSqlAreRedacted() {
        SessionContext.setCurrentUser(account(Role.ADMIN));
        for (SourceFailure failure : SourceFailure.values()) {
            var result = service(f -> { throw new SourceException(failure); }).summarizeCampaign(ALL);
            assertEquals(switch (failure) {
                case NOT_FOUND -> Outcome.NOT_FOUND;
                case INVALID_FILTER -> Outcome.VALIDATION_ERROR;
                case INCOMPLETE_DATA -> Outcome.INCOMPLETE_DATA;
            }, result.outcome());
            assertNull(result.report());
        }
        var result = service(f -> { throw new SQLException("secret SQL PII"); }).summarizeCampaign(ALL);
        assertEquals(Outcome.SYSTEM_ERROR, result.outcome());
        assertFalse(result.toString().contains("secret"));
    }

    @Test void dateAndHouseholdArePassedUnchangedAndInclusive() {
        SessionContext.setCurrentUser(account(Role.ADMIN));
        var filter = new Filter("C_A", DAY, DAY, "H1");
        var result = service(f -> { assertEquals(filter, f); return snapshot(f, List.of(row("H1", "1"))); })
                .summarizeCampaign(filter);
        assertEquals(Outcome.SUCCESS, result.outcome());
        assertEquals(Outcome.VALIDATION_ERROR, service(f -> snapshot(f, List.of()))
                .summarizeCampaign(new Filter("C_A", DAY.minusMonths(1), DAY, null)).outcome());
    }

    @Test void mismatchedOrDuplicatedSnapshotCannotPublishSuccess() {
        SessionContext.setCurrentUser(account(Role.ADMIN));
        var a = row("H1", "1");
        assertEquals(Outcome.INCOMPLETE_DATA, service(f -> snapshot(f, List.of(a, a))).summarizeCampaign(ALL).outcome());
        assertEquals(Outcome.INCOMPLETE_DATA, service(f -> snapshot(f, List.of(a)))
                .summarizeCampaign(new Filter("C_A", null, null, "H2")).outcome());
        assertEquals(Outcome.INCOMPLETE_DATA, service(f -> null).summarizeCampaign(ALL).outcome());
    }

    @Test void logoutReloginSameAccountDuringReadDiscardsOldSuccessAndFailure() throws Exception {
        for (boolean fail : List.of(false, true)) {
            var actor = account(Role.ADMIN);
            SessionContext.setCurrentUser(actor);
            var entered = new CountDownLatch(1);
            var release = new CountDownLatch(1);
            var service = service(f -> {
                entered.countDown();
                try { if (!release.await(5, TimeUnit.SECONDS)) throw new SQLException("timeout"); }
                catch (InterruptedException e) { Thread.currentThread().interrupt(); throw new SQLException(e); }
                if (fail) throw new SourceException(SourceFailure.NOT_FOUND);
                return snapshot(f, List.of(row("H1", "1")));
            });
            var executor = Executors.newSingleThreadExecutor();
            try {
                var pending = executor.submit(() -> service.summarizeCampaign(ALL));
                assertTrue(entered.await(5, TimeUnit.SECONDS));
                SessionContext.clear();
                SessionContext.setCurrentUser(actor);
                release.countDown();
                var result = pending.get(5, TimeUnit.SECONDS);
                assertEquals(Outcome.DENIED, result.outcome());
                assertNull(result.report());
            } finally { release.countDown(); executor.shutdownNow(); }
        }
    }

    @Test void changedRoleOrLogoutDuringReadIsDenied() {
        for (Role role : Arrays.asList(null, Role.RESIDENT, Role.ACCOUNTANT)) {
            SessionContext.setCurrentUser(account(Role.ADMIN));
            var result = service(f -> {
                if (role == null) SessionContext.clear(); else SessionContext.setCurrentUser(account(role));
                return snapshot(f, List.of());
            }).summarizeCampaign(ALL);
            assertEquals(Outcome.DENIED, result.outcome());
            assertNull(result.report());
        }
    }
}
