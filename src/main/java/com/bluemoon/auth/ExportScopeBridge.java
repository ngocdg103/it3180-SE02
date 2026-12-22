package com.bluemoon.auth;

import com.bluemoon.models.Role;
import java.util.Objects;

/**
 * Core-to-export scope separation and post-commit cleanup bridge (contract #90).
 *
 * <p>Core application sessions and managed-export sessions remain independent scopes:
 * export requires ADMIN/ACCOUNTANT and retains original-login + credential-stamp enforcement;
 * core login/own-account supports ADMIN/ACCOUNTANT/RESIDENT with per-process logout semantics.
 */
public interface ExportScopeBridge {

    ExportScopeBridge NO_OP = new ExportScopeBridge() {
        @Override public void onCoreLogout(String loginId) { }
        @Override public void onPasswordCommitted(long actorUserId, String initiatingLoginId) { }
    };

    record ExportAuthority(
            long actorUserId,
            String username,
            Role role,
            String loginId,
            String credentialStamp) {
        public ExportAuthority {
            if (actorUserId <= 0L) {
                throw new IllegalArgumentException("actorUserId must be positive");
            }
            Objects.requireNonNull(username, "username");
            Objects.requireNonNull(role, "role");
            Objects.requireNonNull(loginId, "loginId");
            Objects.requireNonNull(credentialStamp, "credentialStamp");
            if (role != Role.ADMIN && role != Role.ACCOUNTANT) {
                throw new IllegalArgumentException("Export scope requires ADMIN or ACCOUNTANT");
            }
        }

        @Override
        public String toString() {
            return "ExportAuthority[actorUserId=" + actorUserId + ", role=" + role + ", loginId=" + loginId + "]";
        }
    }

    record MintedExportSession(String bearerToken, ExportAuthority authority) {
        public MintedExportSession {
            Objects.requireNonNull(bearerToken, "bearerToken");
            if (!TrustedAuthWire.isValidBearerFormat(bearerToken)) {
                throw new IllegalArgumentException("Invalid export bearer token format");
            }
            Objects.requireNonNull(authority, "authority");
        }

        @Override
        public String toString() {
            return "MintedExportSession[authority=" + authority + "]";
        }
    }

    /**
     * Server-only minting/binding of a managed-export session from verified core {@link ExportAuthority}.
     * Default implementation refuses minting so {@link #NO_OP} can never issue export authority.
     */
    default java.util.Optional<MintedExportSession> mintExportSession(ExportAuthority authority) {
        return java.util.Optional.empty();
    }

    /** Best-effort revocation of a newly minted export bearer token on post-mint fence race. */
    default void revokeExportToken(String exportBearerToken) { }

    /** Best-effort revocation of managed-export authority linked to {@code loginId} on core logout. */
    void onCoreLogout(String loginId);

    /**
     * Best-effort post-commit cleanup of managed-export sessions after password change commits.
     * Authoritative revocation already happens at password commit because export checks
     * {@code credential_stamp == sha256(users.password_hash)}.
     */
    void onPasswordCommitted(long actorUserId, String initiatingLoginId);
}
