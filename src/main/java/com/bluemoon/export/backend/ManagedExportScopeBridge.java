package com.bluemoon.export.backend;

import com.bluemoon.auth.ExportScopeBridge;
import com.bluemoon.auth.TrustedAuthWire;
import java.sql.SQLException;
import java.util.Objects;
import java.util.Optional;

/**
 * Production {@link ExportScopeBridge} linking trusted core Auth (#92) to managed export (#89).
 *
 * <p>Mints export tokens exclusively from verified server-derived {@link ExportAuthority}; cleanup
 * hooks on core logout and password change remain best-effort while {@link ExportAuth} enforces the
 * durable core login + epoch + credential-stamp fence on every request and guard.
 */
public final class ManagedExportScopeBridge implements ExportScopeBridge {
    private final ExportAuth exportAuth;

    public ManagedExportScopeBridge(ExportAuth exportAuth) {
        this.exportAuth = Objects.requireNonNull(exportAuth, "exportAuth");
    }

    @Override
    public Optional<MintedExportSession> mintExportSession(ExportAuthority authority) {
        if (authority == null) {
            return Optional.empty();
        }
        try {
            return Optional.of(exportAuth.mintFromCoreAuthority(authority));
        } catch (Exception failure) {
            return Optional.empty();
        }
    }

    @Override
    public void revokeExportToken(String exportBearerToken) {
        if (!TrustedAuthWire.isValidBearerFormat(exportBearerToken)) {
            return;
        }
        try {
            exportAuth.revokeTokenHash(TrustedAuthWire.sha256Hex(exportBearerToken));
        } catch (SQLException ignored) {
            // Durable core login fence already blocks authority even if best-effort cleanup fails.
        }
    }

    @Override
    public void onCoreLogout(String loginId) {
        try {
            exportAuth.revokeByLoginId(loginId);
        } catch (SQLException ignored) {
            // Durable core_sessions.active=0 already revokes linked export authority.
        }
    }

    @Override
    public void onPasswordCommitted(long actorUserId, String initiatingLoginId) {
        try {
            exportAuth.revokeActiveSessionsForActor(actorUserId);
        } catch (SQLException ignored) {
            // Durable credential_stamp + initiating core_sessions.active=0 already enforce revocation.
        }
    }
}
