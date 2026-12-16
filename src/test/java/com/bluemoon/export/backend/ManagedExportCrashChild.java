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
            var auth=new ExportAuth(accounts::open,sessions::open,lease.epoch);String token=auth.login("actor100","fixture-pass").token();
            var store=new ManagedStore(runtime::open,worker::open,auth,lease.epoch,p->{if(p.name().equals(args[1]))Runtime.getRuntime().halt(44);});
            var service=new CatalogExportService(store,new FeeCatalogDAO(source::open),Base64.getDecoder().decode(System.getenv("ME_FINGERPRINT_KEY")));
            var preview=service.preview(token,Filter.defaults(java.time.Clock.systemUTC()));
            var fields=new HashMap<String,String>(Map.of("id",args[0],"preview",preview.data().get("preview"),"codes","A,M,V","recipient","PRIVATE_RECIPIENT","purpose","PRIVATE_PURPOSE"));
            fields.put("fingerprint",CatalogExportService.requestFingerprint(fields));service.create(token,fields);
        }
        throw new AssertionError("Crash checkpoint not reached");
    }
}
