package com.bluemoon.services;

import com.bluemoon.config.*;
import com.bluemoon.dao.ResidenceDAO;
import com.bluemoon.models.*;
import java.nio.file.Path;
import java.time.Clock;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Supplier;

/** Protected operator process only. No desktop construction, JDBC fallback or production navigation.
 * Database/paths/policy are operator configuration; callers supply no credentials, actor or role.
 * Every operation and audit re-resolves the live core bearer. No global SessionContext mutation.
 */
public final class TrustedMaintenanceOperator {
    private final TrustedAuthBackendService core;
    private final DatabaseConnection backupSource,restoreTarget,residence;
    private final BackupPolicy policy;
    private final Clock clock;
    public TrustedMaintenanceOperator(TrustedAuthBackendService core,DatabaseConnection backupSource,
            DatabaseConnection restoreTarget,DatabaseConnection residence,BackupPolicy policy,Clock clock) {
        this.core=Objects.requireNonNull(core);this.backupSource=Objects.requireNonNull(backupSource);
        this.restoreTarget=Objects.requireNonNull(restoreTarget);this.residence=Objects.requireNonNull(residence);
        this.policy=Objects.requireNonNull(policy);this.clock=Objects.requireNonNull(clock);
    }
    private Supplier<Optional<Account>> actor(String bearer) {
        return ()->{var current=core.currentAccount(bearer);return current.authorized()?Optional.of(current.account()):Optional.empty();};
    }
    private AuthorizationService permissions(String bearer) {
        return new AuthorizationService() {
            public boolean canAccess(Permission p){return core.hasPermission(bearer,p);}
            public void requirePermission(Permission p){if(!canAccess(p))throw new AccessDeniedException("Trusted operator permission denied");}
            public boolean canAccessApartment(String apartment,Permission p){return false;}
            public void requireApartmentPermission(String apartment,Permission p){throw new AccessDeniedException("No operator apartment scope");}
        };
    }
    private BackupRestoreService backupService(String bearer,Permission permission) {
        return new BackupRestoreService(backupSource,permissions(bearer),
                new SessionAuditTrail(()->core.authorize(bearer,permission),clock),clock,policy);
    }
    public BackupRestoreService.Report backup(String bearer,Path directory)throws BackupRestoreService.Refused {
        return backupService(bearer,Permission.DATA_BACKUP).backup(directory);
    }
    public BackupRestoreService.Report restore(String bearer,Path directory)throws BackupRestoreService.Refused {
        return backupService(bearer,Permission.DATA_RESTORE).restore(directory,restoreTarget);
    }
    public ResidenceService residence(String bearer) {
        var actor=actor(bearer);
        // No BQT registry is available: confirmBaseline remains UNAVAILABLE, with no synthetic substitution.
        return new ResidenceServiceImpl(new ResidenceDAO(residence,new SessionAuditTrail(actor,clock),actor),
                permissions(bearer),clock,BaselineEvidenceVerifier.UNAVAILABLE);
    }
}
