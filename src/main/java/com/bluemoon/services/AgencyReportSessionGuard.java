package com.bluemoon.services;

import com.bluemoon.models.Account;
import com.bluemoon.models.Permission;
import com.bluemoon.models.Role;
import java.util.Objects;

/** Trusted session capture/rechecks; never installs or restores a session on workers. */
public final class AgencyReportSessionGuard {
    private final AuthorizationService authorization;
    public AgencyReportSessionGuard(AuthorizationService authorization) {
        this.authorization = Objects.requireNonNull(authorization);
    }
    public Lease capture() {
        authorization.requirePermission(Permission.AGENCY_REPORT_GENERATE);
        Account account = SessionContext.getCurrentUser().orElseThrow(AgencyReportSessionGuard::denied);
        long generation = SessionContext.sessionIdFor(account);
        if (generation <= 0 || account.role() != Role.ADMIN) { throw denied(); }
        var lease = new Lease(account, generation);
        requireLive(lease);
        return lease;
    }
    public void requireLive(Lease lease) {
        authorization.requirePermission(Permission.AGENCY_REPORT_GENERATE);
        if (!isLive(lease)) { throw denied(); }
    }
    public boolean isLive(Lease lease) {
        if (lease == null) { return false; }
        return SessionContext.currentAccountForSession(lease.generation()).filter(current ->
                current.userId() == lease.actor().userId()
                        && current.username().equals(lease.actor().username())
                        && current.role() == Role.ADMIN && current.role() == lease.actor().role()).isPresent();
    }
    /** Caller releases subscription on view close. Listener never publishes UI or resident content. */
    public AutoCloseable onInvalidation(Lease lease, Runnable revoke) {
        Objects.requireNonNull(revoke);
        AutoCloseable subscription = SessionContext.addListener(ignored -> { if (!isLive(lease)) { revoke.run(); } });
        if (!isLive(lease)) { revoke.run(); }
        return subscription;
    }
    public record Lease(Account actor, long generation) {
        public Lease { Objects.requireNonNull(actor); }
        @Override public String toString() { return "AgencyReportSessionLease[redacted]"; }
    }
    private static AccessDeniedException denied() { return new AccessDeniedException("AGENCY_REPORT_ACCESS_DENIED"); }
}
