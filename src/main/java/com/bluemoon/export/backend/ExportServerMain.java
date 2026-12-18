package com.bluemoon.export.backend;

import com.bluemoon.dao.FeeCatalogDAO;
import com.bluemoon.dao.MySqlTrustedAuthRepository;
import com.bluemoon.services.TrustedAuthBackendService;
import java.net.*;
import java.nio.file.*;
import java.security.*;
import javax.net.ssl.*;
import java.util.*;

/** Launch ONLY as protected server OS identity. No navigation registration in the desktop. */
public final class ExportServerMain {
    private ExportServerMain(){}
    public static SSLContext tls(Path keyStore,char[] password)throws Exception {
        var store=KeyStore.getInstance("PKCS12");try(var in=Files.newInputStream(keyStore)){store.load(in,password);}
        var km=KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());km.init(store,password);
        var ssl=SSLContext.getInstance("TLS");ssl.init(km.getKeyManagers(),null,null);return ssl;
    }
    public static void main(String[] args){
        try{
            // JDK HTTP server response/header deadlines also bound a stalled socket writer.
            System.setProperty("sun.net.httpserver.maxReqTime","15");System.setProperty("sun.net.httpserver.maxRspTime","30");System.setProperty("sun.net.httpserver.maxReqHeaders","32");
            var runtime=ExportDatabase.environment("ME_RUNTIME");var worker=ExportDatabase.environment("ME_WORKER");var authStore=ExportDatabase.environment("ME_AUTH_STORE");var accounts=ExportDatabase.environment("ME_ACCOUNTS");var source=ExportDatabase.environment("ME_SOURCE");var core=ExportDatabase.environment("ME_CORE");
            var lease=new BackendLease(runtime::open);var auth=new ExportAuth(accounts::open,authStore::open,core::open,lease.epoch);
            var bridge=new ManagedExportScopeBridge(auth);
            var coreAuth=new TrustedAuthBackendService(new MySqlTrustedAuthRepository(core::open),bridge,lease.epoch);
            var store=new ManagedStore(runtime::open,worker::open,auth,lease.epoch);
            byte[] key=Base64.getDecoder().decode(System.getenv("ME_FINGERPRINT_KEY"));
            var service=new CatalogExportService(store,new FeeCatalogDAO(source::open),key);
            char[] password=System.getenv("ME_TLS_PASSWORD").toCharArray();var ssl=tls(Path.of(System.getenv("ME_TLS_KEYSTORE")),password);Arrays.fill(password,'\0');
            var server=new ExportHttpServer(new InetSocketAddress(System.getenv().getOrDefault("ME_BIND","127.0.0.1"),Integer.parseInt(System.getenv().getOrDefault("ME_PORT","8443"))),ssl,lease,auth,service,coreAuth);
            Runtime.getRuntime().addShutdownHook(new Thread(()->{server.close();try{lease.close();}catch(Exception ignored){}}));
            server.start();System.out.println("MANAGED_EXPORT_READY");
        }catch(Exception failure){System.err.println("MANAGED_EXPORT_STARTUP_DENIED");System.exit(1);}
    }
}
