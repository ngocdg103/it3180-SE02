package com.bluemoon.dao;

import com.bluemoon.config.DatabaseConfig;
import com.bluemoon.services.AgencyReportWork;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.SQLTimeoutException;
import java.util.Locale;
import java.util.Objects;
import java.util.Properties;
import java.util.concurrent.TimeUnit;

/** Dedicated port: unlike DatabaseConnection, acquisition/read bounds follow the remaining work deadline. */
@FunctionalInterface
public interface AgencyReportConnections {
    Connection open(AgencyReportWork work) throws SQLException;

    static AgencyReportConnections mysql(DatabaseConfig config) {
        Objects.requireNonNull(config);
        // URL properties override Properties in Connector/J. Reject competing resource controls.
        String url = config.url().toLowerCase(Locale.ROOT);
        for (String key : new String[]{"connecttimeout", "sockettimeout", "usecursorfetch",
                "useserverprepstmts", "defaultfetchsize", "autoreconnect", "allowmultiqueries"}) {
            if (url.contains(key + "=")) { throw new IllegalArgumentException("VALIDATION_ERROR"); }
        }
        return work -> {
            if (work == null || work.expired()) { throw new SQLTimeoutException("TIMEOUT"); }
            int timeout = (int) Math.max(1, Math.min(5000,
                    TimeUnit.NANOSECONDS.toMillis(work.remainingNanos())));
            var properties = new Properties();
            properties.setProperty("user", config.username());
            properties.setProperty("password", config.password());
            properties.setProperty("connectTimeout", Integer.toString(timeout));
            properties.setProperty("socketTimeout", Integer.toString(timeout));
            properties.setProperty("useCursorFetch", "true");
            properties.setProperty("useServerPrepStmts", "true");
            properties.setProperty("defaultFetchSize", "256");
            properties.setProperty("autoReconnect", "false");
            properties.setProperty("allowMultiQueries", "false");
            Connection c = DriverManager.getConnection(config.url(), properties);
            if (work.expired()) { c.close(); throw new SQLTimeoutException("TIMEOUT"); }
            return c;
        };
    }
}
