package com.bluemoon.services;

import com.bluemoon.config.*;
import com.bluemoon.dao.FeeCatalogDAO;
import com.bluemoon.models.Role;
import java.util.UUID;

public final class ManagedFeeCatalogExportCrashChild {
    public static void main(String[] args) throws Exception {
        FeeCategorySessionFixture.use(Role.ACCOUNTANT);var db=new DatabaseConnection(DatabaseConfig.load());
        var point=ManagedFeeCatalogExportPrototype.Point.valueOf(args[1]);
        try(var service=new ManagedFeeCatalogExportPrototype(db::getConnection,new FeeCatalogDAO(db),4*1024*1024,p->{if(p==point)Runtime.getRuntime().halt(44);})){service.export(ManagedFeeCatalogExportPrototypeMySqlIT.request(service,UUID.fromString(args[0])));}
        throw new AssertionError("Crash point not reached");
    }
}
