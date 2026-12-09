package com.bluemoon.dao;

import java.lang.reflect.Proxy;
import java.sql.Connection;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ResidenceSyntheticBoundaryTest {
    Connection catalog(String name){return (Connection)Proxy.newProxyInstance(Connection.class.getClassLoader(),new Class[]{Connection.class},(p,m,a)->{
        if(m.getName().equals("getCatalog"))return name;throw new AssertionError("No real database calls allowed");
    });}
    @Test void syntheticEvidenceNeverAcceptedForProductionOrDemoCatalogsEvenWithTestOptIn()throws Exception{
        assertFalse(ResidenceTimeline.syntheticContext(catalog("bluemoon_production")));
        assertFalse(ResidenceTimeline.syntheticContext(catalog("bluemoon_demo")));
    }
    @Test void testCatalogStillRequiresExplicitTestProcessOptIn()throws Exception{
        assertEquals("1".equals(System.getenv("BLUEMOON_MYSQL_TEST")),ResidenceTimeline.syntheticContext(catalog("bluemoon_synthetic_test")));
    }
    @Test void absentResidenceMigrationCannotImplicitlyApproveAnUnknownHeadCandidate()throws Exception{
        var rows=(java.sql.ResultSet)Proxy.newProxyInstance(java.sql.ResultSet.class.getClassLoader(),new Class[]{java.sql.ResultSet.class},(p,m,a)->m.getName().equals("next")?false:null);
        var meta=(java.sql.DatabaseMetaData)Proxy.newProxyInstance(java.sql.DatabaseMetaData.class.getClassLoader(),new Class[]{java.sql.DatabaseMetaData.class},(p,m,a)->rows);
        var connection=(Connection)Proxy.newProxyInstance(Connection.class.getClassLoader(),new Class[]{Connection.class},(p,m,a)->m.getName().equals("getCatalog")?"synthetic_test":meta);
        assertTrue(ResidenceHeadEligibility.blocked(connection,1));
    }
}
