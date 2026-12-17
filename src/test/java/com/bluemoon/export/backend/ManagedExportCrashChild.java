package com.bluemoon.export.backend;

import com.bluemoon.export.*;
import com.bluemoon.dao.FeeCatalogDAO;
import com.bluemoon.models.FeeCatalog.*;
import java.util.*;

/** TEST entry only; no production fault endpoint or environment hook. */
public final class ManagedExportCrashChild {
    public static void main(String[] args)throws Exception {
        var runtime=ExportDatabase.environment("ME_RUNTIME");var worker=ExportDatabase.environment("ME_WORKER");var accounts=ExportDatabase.environment("ME_ACCOUNTS");var sessions=ExportDatabase.environment("ME_AUTH_STORE");var source=ExportDatabase.environment("ME_SOURCE");
        try(var lease=new BackendLease(runtime::open)){
            boolean linked="1".equals(System.getenv("ME_LINKED_CORE_TEST"));
            var core=linked?ExportDatabase.environment("ME_CORE"):null;
            var auth=linked?new ExportAuth(accounts::open,sessions::open,core::open,lease.epoch):new ExportAuth(accounts::open,sessions::open,lease.epoch);
            String token;
            if(linked){
                var service=new com.bluemoon.services.TrustedAuthBackendService(new com.bluemoon.dao.MySqlTrustedAuthRepository(core::open),new ManagedExportScopeBridge(auth),lease.epoch);
                var login=service.login("actor100","fixture-pass");if(!login.authResult().isSuccess())throw new AssertionError("Core login refused");
                var minted=service.mintExportSession(login.bearerToken());if(!minted.authorized())throw new AssertionError("Core/export mint refused");token=minted.exportBearerToken();
            }else token=auth.login("actor100","fixture-pass").token();
            var store=new ManagedStore(runtime::open,worker::open,auth,lease.epoch,p->{if(p.name().equals(args[1]))Runtime.getRuntime().halt(44);});
            var service=new CatalogExportService(store,new FeeCatalogDAO(source::open),Base64.getDecoder().decode(System.getenv("ME_FINGERPRINT_KEY")));
            var preview=service.preview(token,Filter.defaults(java.time.Clock.systemUTC()));
            var fields=new HashMap<String,String>(Map.of("id",args[0],"preview",preview.data().get("preview"),"codes","A,M,V","recipient","PRIVATE_RECIPIENT","purpose","PRIVATE_PURPOSE"));
            fields.put("fingerprint",CatalogExportService.requestFingerprint(fields));service.create(token,fields);
        }
        throw new AssertionError("Crash checkpoint not reached");
    }
}
