package com.bluemoon.services;

import com.bluemoon.config.*;
import com.bluemoon.dao.FeeCatalogDAO;
import com.bluemoon.models.*;
import com.bluemoon.models.FeeCatalog.*;
import com.bluemoon.views.FeeCatalogGateway.ExportRequest;
import java.nio.file.Path;
import java.time.*;
import java.util.List;

/** Actual process halt test worker. Not shipped in the application. */
public final class FeeCatalogCrashChild {
    public static void main(String[] args) throws Exception {
        FeeCategorySessionFixture.use(Role.ACCOUNTANT);
        var db=new DatabaseConnection(DatabaseConfig.load());var root=Path.of(args[0]);var point=FeeCatalogService.Point.valueOf(args[1]);
        try(var service=new FeeCatalogService(new FeeCatalogDAO(db),root.resolve("journal"),new CatalogExportAudit(db,Clock.systemUTC()),
            at->{if(at==point)Runtime.getRuntime().halt(21);},(from,to)->CatalogAtomicMove.move(from,to,false))){
            var p=service.preview(new Filter(LocalDate.of(2026,12,14),null,FeeStatus.DANG_AP_DUNG)).data();
            service.export(new ExportRequest(p.token(),List.of("SVC_A"),new Metadata("TEST recipient","TEST purpose"),root.resolve("result.csv")));
        }
        throw new AssertionError("Crash point not reached");
    }
}
