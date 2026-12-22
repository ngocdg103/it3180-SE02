package com.bluemoon.services;
import java.nio.file.*;
import java.io.*;
import java.security.*;
import javax.net.ssl.*;
import static org.junit.jupiter.api.Assertions.*;
/** Dev-2 owned verified loopback TLS fixture for desktop/backend integration. */
public final class Dev2LoopbackTls {
    public static SSLContext create(Path tempDir) throws Exception {
        Path p12 = tempDir.resolve("loopback.p12");
        String keytool = Path.of(System.getProperty("java.home"), "bin", "keytool").toString();
        var proc = new ProcessBuilder(
                keytool, "-genkeypair", "-alias", "bluemoon-test",
                "-keyalg", "RSA", "-keysize", "2048", "-validity", "2",
                "-storetype", "PKCS12", "-keystore", p12.toString(),
                "-storepass", "testpass", "-keypass", "testpass",
                "-dname", "CN=127.0.0.1", "-ext", "SAN=IP:127.0.0.1,DNS:localhost")
                .redirectErrorStream(true)
                .start();
        String out = new String(proc.getInputStream().readAllBytes());
        assertEquals(0, proc.waitFor(), "keytool failed: " + out);

        KeyStore ks = KeyStore.getInstance("PKCS12");
        try (InputStream in = Files.newInputStream(p12)) {
            ks.load(in, "testpass".toCharArray());
        }
        var kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
        kmf.init(ks, "testpass".toCharArray());
        var tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        tmf.init(ks);
        var ssl = SSLContext.getInstance("TLS");
        ssl.init(kmf.getKeyManagers(), tmf.getTrustManagers(), null);
        return ssl;
    }
}
