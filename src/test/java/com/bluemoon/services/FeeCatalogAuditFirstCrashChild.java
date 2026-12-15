package com.bluemoon.services;

import com.bluemoon.config.*;
import com.bluemoon.models.AuditOutcome;
import java.nio.file.Path;
import java.time.Clock;
import java.util.UUID;

/** Experimental protocol counterexample only; never used by the application. */
public final class FeeCatalogAuditFirstCrashChild {
    public static void main(String[] args) throws Exception {
        var e=FeeCatalogAuditFirstProofMySqlIT.prepare(Path.of(args[0]),UUID.fromString(args[1]));
        new CatalogExportAudit(new DatabaseConnection(DatabaseConfig.load()),Clock.systemUTC()).append(e,AuditOutcome.SUCCESS);
        Runtime.getRuntime().halt(33);
    }
}
