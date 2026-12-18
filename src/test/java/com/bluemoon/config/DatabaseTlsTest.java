package com.bluemoon.config;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class DatabaseTlsTest {
    @Test void verifiedIdentityRequiredAndAmbiguousDowngradesRejected() {
        DatabaseTls.requireVerifiedIdentity("jdbc:mysql://db.internal/source?sslMode=VERIFY_IDENTITY");
        DatabaseTls.requireVerifiedIdentity("jdbc:mysql://db.internal/source?connectTimeout=5000&sslMode=VERIFY_IDENTITY&socketTimeout=10000");
        for (String url : new String[]{"jdbc:mysql://db/source", "jdbc:mysql://db/source?sslMode=DISABLED",
                "jdbc:mysql://db/source?sslMode=REQUIRED", "jdbc:mysql://db/source?sslMode=VERIFY_CA",
                "jdbc:mysql://db/source?sslMode=VERIFY_IDENTITY&sslMode=DISABLED",
                "jdbc:mysql://db/source?sslMode=VERIFY_IDENTITY&%73slMode=DISABLED",
                "jdbc:mysql://db/source?SSLMODE=VERIFY_IDENTITY"}) {
            assertThrows(IllegalArgumentException.class, () -> DatabaseTls.requireVerifiedIdentity(url));
        }
    }
}
