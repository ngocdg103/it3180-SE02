package com.bluemoon.services;

import com.bluemoon.models.Account;
import com.bluemoon.models.ChargeStatus;
import com.bluemoon.models.Permission;
import com.bluemoon.models.Role;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.*;
import static com.bluemoon.services.FinanceReportService.Outcome.*;

/** Read-only orchestration/aggregation; no SQL, current-resident lookup or financial writes. */
public final class FinanceReportServiceImpl implements FinanceReportService {
    private static final BigDecimal ZERO = BigDecimal.ZERO.setScale(2);
    private static final ZoneId PAYMENT_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
    private final Repository repository;
    private final AuthorizationService authorization;

    public FinanceReportServiceImpl(Repository repository) {
        this(repository, new RoleBasedAuthorizationService(null));
    }
    public FinanceReportServiceImpl(Repository repository, AuthorizationService authorization) {
        this.repository = Objects.requireNonNull(repository);
        this.authorization = Objects.requireNonNull(authorization);
    }

    @Override public Result summarizePeriod(String kyThu) {
        Account actor;
        long generation;
        synchronized (SessionContext.class) {
            actor = SessionContext.getCurrentUser().orElse(null);
            generation = SessionContext.sessionIdFor(actor);
            if (generation <= 0 || !authorized(actor)) return refused(DENIED);
        }
        Result result;
        try {
            if (kyThu == null || !kyThu.matches("[1-9][0-9]{3}-(0[1-9]|1[0-2])")) {
                result = refused(VALIDATION_ERROR);
            } else {
                result = aggregate(kyThu, repository.readSnapshot(kyThu));
            }
        } catch (SourceException failure) {
            result = refused(failure.failure() == SourceFailure.NOT_FOUND ? NOT_FOUND : INCOMPLETE_DATA);
        } catch (SQLException failure) {
            result = refused(failure.getErrorCode() == 1205 || failure.getErrorCode() == 1213 ? BUSY : SYSTEM_ERROR);
        } catch (RuntimeException failure) {
            result = refused(SYSTEM_ERROR);
        }
        // Recheck failures too. Same-user logout/relogin must not receive an old response.
        synchronized (SessionContext.class) {
            var live = SessionContext.currentAccountForSession(generation).orElse(null);
            if (live == null || live.userId() != actor.userId() || !live.username().equals(actor.username())
                    || live.role() != actor.role() || !authorized(live)) return refused(DENIED);
            return result;
        }
    }

    private boolean authorized(Account actor) {
        try {
            return actor != null && (actor.role() == Role.ADMIN || actor.role() == Role.ACCOUNTANT)
                    && authorization.canAccess(Permission.DEBT_REPORT_VIEW);
        } catch (RuntimeException unavailable) { return false; }
    }

    private static Result aggregate(String period, Snapshot source) {
        if (source == null || !period.equals(source.kyThu()) || source.asOf() == null
                || !SOURCE_VERSION.equals(source.sourceVersion()) || !source.referencesVerified()
                || source.expectedInvoiceCount() < 0 || !money(source.expectedBilled())
                || source.invoices() == null || source.payments() == null
                || source.expectedInvoiceCount() != source.invoices().size()) return refused(INCOMPLETE_DATA);
        var invoices = new HashMap<String, Invoice>();
        var apartments = new HashSet<String>();
        for (var row : source.invoices()) {
            if (!validInvoice(period, row) || invoices.putIfAbsent(row.invoiceId(), row) != null
                    || !apartments.add(row.apartmentCode())) return refused(INCOMPLETE_DATA);
        }
        var requestIds = new HashSet<UUID>();
        var paidByInvoice = new HashMap<String, BigDecimal>();
        var lastPaid = new HashMap<String, LocalDate>();
        LocalDate snapshotDay = LocalDate.ofInstant(source.asOf(), PAYMENT_ZONE);
        for (var payment : source.payments()) {
            if (payment == null || !invoices.containsKey(payment.invoiceId()) || !money(payment.amount())
                    || payment.amount().signum() <= 0 || payment.paidOn() == null
                    || payment.paidOn().getYear() < 1000 || payment.paidOn().getYear() > 9999
                    || payment.paidOn().isAfter(snapshotDay)) return refused(INCOMPLETE_DATA);
            UUID id;
            try { id = UUID.fromString(payment.requestId()); }
            catch (IllegalArgumentException | NullPointerException invalid) { return refused(INCOMPLETE_DATA); }
            if (!id.toString().equals(payment.requestId()) || !requestIds.add(id)) return refused(INCOMPLETE_DATA);
            paidByInvoice.merge(payment.invoiceId(), payment.amount(), BigDecimal::add);
            lastPaid.merge(payment.invoiceId(), payment.paidOn(), (a, b) -> a.isAfter(b) ? a : b);
        }
        var details = new ArrayList<Detail>();
        BigDecimal billed = ZERO, paid = ZERO, debt = ZERO, surplus = ZERO;
        int settled = 0;
        for (var row : source.invoices()) {
            if (row.paid().compareTo(paidByInvoice.getOrDefault(row.invoiceId(), ZERO)) != 0)
                return refused(INCOMPLETE_DATA);
            BigDecimal positive = row.signedRemaining().max(ZERO);
            BigDecimal negative = row.signedRemaining().negate().max(ZERO);
            billed = billed.add(row.billed()); paid = paid.add(row.paid());
            debt = debt.add(positive); surplus = surplus.add(negative);
            if (row.storedStatus() == ChargeStatus.DA_DONG_DU || row.storedStatus() == ChargeStatus.DONG_THUA) settled++;
            details.add(new Detail(row.invoiceId(), row.householdCode(), row.apartmentCode(), row.snapshotArea(),
                    row.snapshotResidentCount(), exact(row.billed()), exact(row.paid()), exact(row.signedRemaining()),
                    exact(positive), exact(negative), row.storedStatus(), lastPaid.get(row.invoiceId())));
        }
        if (billed.compareTo(source.expectedBilled()) != 0 || debt.subtract(surplus).compareTo(billed.subtract(paid)) != 0
                || billed.signum() == 0 && paid.signum() != 0) return refused(INCOMPLETE_DATA);
        BigDecimal rate = billed.signum() == 0 ? ZERO : paid.multiply(BigDecimal.valueOf(100)).divide(billed, 2, RoundingMode.HALF_UP);
        details.sort(Comparator.comparing(Detail::apartmentCode).thenComparing(Detail::invoiceId));
        return new Result(SUCCESS, new Report(period, source.asOf(), details.size(), settled,
                exact(billed), exact(paid), exact(debt), exact(surplus), rate, details));
    }

    private static boolean validInvoice(String period, Invoice row) {
        if (row == null || !period.equals(row.kyThu()) || !text(row.invoiceId()) || !text(row.householdCode())
                || !text(row.apartmentCode()) || row.snapshotArea() == null || row.snapshotArea().signum() <= 0
                || row.snapshotResidentCount() < 0 || !money(row.billed()) || !money(row.paid())
                || row.signedRemaining() == null || row.signedRemaining().stripTrailingZeros().scale() > 0
                || row.signedRemaining().compareTo(row.billed().subtract(row.paid())) != 0
                || row.storedStatus() == null || row.lineAmounts() == null) return false;
        BigDecimal lines = ZERO;
        for (var amount : row.lineAmounts()) {
            if (!money(amount)) return false;
            lines = lines.add(amount);
        }
        if (lines.compareTo(row.billed()) != 0 || row.billed().signum() == 0 && row.paid().signum() > 0) return false;
        if (row.billed().signum() == 0)
            return row.storedStatus() == ChargeStatus.CHUA_DONG || row.storedStatus() == ChargeStatus.DA_DONG_DU;
        ChargeStatus expected = row.paid().signum() == 0 ? ChargeStatus.CHUA_DONG
                : row.signedRemaining().signum() > 0 ? ChargeStatus.DONG_THIEU
                : row.signedRemaining().signum() == 0 ? ChargeStatus.DA_DONG_DU : ChargeStatus.DONG_THUA;
        return row.storedStatus() == expected;
    }
    private static boolean text(String value) { return value != null && !value.isBlank() && value.equals(value.strip()); }
    private static boolean money(BigDecimal value) { return value != null && value.signum() >= 0 && value.stripTrailingZeros().scale() <= 0; }
    private static BigDecimal exact(BigDecimal value) { return value.setScale(2, RoundingMode.UNNECESSARY); }
    private static Result refused(Outcome outcome) { return new Result(outcome, null); }
}
