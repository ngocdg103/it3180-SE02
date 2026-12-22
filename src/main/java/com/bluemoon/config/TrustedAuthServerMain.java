package com.bluemoon.config;

import com.bluemoon.auth.ExportScopeBridge;
import com.bluemoon.auth.TrustedAuthHttpServer;
import com.bluemoon.dao.MySqlTrustedAuthRepository;
import com.bluemoon.export.backend.ExportDatabase;
import com.bluemoon.export.backend.ExportServerMain;
import com.bluemoon.services.TrustedAuthBackendService;
import java.net.InetSocketAddress;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.UUID;

/** Protected server process only. Core Auth launch wiring; managed export acceptance remains separately gated. */
public final class TrustedAuthServerMain {
    private TrustedAuthServerMain() { }
    public static void main(String[] args) {
        try {
            var environment = System.getenv();
            var source = ExportDatabase.environment("ME_CORE");
            var repository = new MySqlTrustedAuthRepository(source::open);
            // #92 does not yet supply a linked export scope minter/route. NO_OP never mints export authority.
            var backend = new TrustedAuthBackendService(repository, ExportScopeBridge.NO_OP, UUID.randomUUID().toString());
            char[] password = environment.get("ME_TLS_PASSWORD").toCharArray();
            var ssl = ExportServerMain.tls(Path.of(environment.get("ME_TLS_KEYSTORE")), password);
            Arrays.fill(password, '\0');
            var server = new TrustedAuthHttpServer(new InetSocketAddress(
                    environment.getOrDefault("BM_AUTH_BIND", "127.0.0.1"),
                    Integer.parseInt(environment.getOrDefault("BM_AUTH_PORT", "8444"))), ssl, backend);
            Runtime.getRuntime().addShutdownHook(new Thread(server::close));
            server.start();
            System.out.println("TRUSTED_AUTH_READY");
        } catch (Exception failure) {
            System.err.println("TRUSTED_AUTH_STARTUP_DENIED");
            System.exit(1);
        }
    }
}
