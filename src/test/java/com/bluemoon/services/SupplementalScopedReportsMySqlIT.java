package com.bluemoon.services;

import com.bluemoon.auth.ExportScopeBridge;
import com.bluemoon.config.*;
import com.bluemoon.dao.*;
import com.bluemoon.export.backend.ExportDatabase;
import com.bluemoon.models.*;
import com.bluemoon.views.*;
import java.math.BigDecimal;
import java.sql.*;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import static org.junit.jupiter.api.Assertions.*;

/** Unregistered report factories: real scoped JDBC paths only, no navigation/GUI acceptance claim. */
@EnabledIfEnvironmentVariable(named="BLUEMOON_MYSQL_TEST",matches="1")
@Timeout(120)
class SupplementalScopedReportsMySqlIT {
    static DatabaseConnection setup,desktop;
    static TrustedAuthBackendService core;
    static TrustedMaintenanceOperator operator;
    static final String PASSWORD="SupplementalTest123";
    static final List<String> tokens=new ArrayList<>();
    static DatabaseConnection connection(DatabaseConfig config,String prefix)throws Exception {
        return new DatabaseConnection(config.withAccount(System.getenv(prefix+"_USER"),System.getenv(prefix+"_PASSWORD")).withUrl(System.getenv(prefix+"_URL")));
    }
    @BeforeAll static void fixture()throws Exception {
        var config=DatabaseConfig.load();setup=new DatabaseConnection(config);assertTrue(config.url().contains("_test?"));
        desktop=connection(config,"ME_DESKTOP");
        core=new TrustedAuthBackendService(new MySqlTrustedAuthRepository(ExportDatabase.environment("ME_CORE")::open),ExportScopeBridge.NO_OP,UUID.randomUUID().toString());
        var backup=connection(config,"ME_OPERATOR_BACKUP");
        var target=new DatabaseConnection(config.withAccount(System.getenv("ME_OPERATOR_BACKUP_USER"),System.getenv("ME_OPERATOR_BACKUP_PASSWORD")).withUrl(System.getenv("ME_OPERATOR_TARGET_URL")));
        operator=new TrustedMaintenanceOperator(core,backup,target,connection(config,"ME_OPERATOR_RESIDENCE"),new BackupPolicy("TEST",Set.of(),BackupPolicy.APPROVED_DATASETS),Clock.systemUTC());
        try(var c=setup.getConnection();var q=c.prepareStatement("INSERT INTO users(id,username,password_hash,ho_ten,role) VALUES(?,?,?,?,?)")) {
            for(Role role:Role.values()){q.setLong(1,18000+role.ordinal());q.setString(2,"supp"+role.ordinal());q.setString(3,org.mindrot.jbcrypt.BCrypt.hashpw(PASSWORD,org.mindrot.jbcrypt.BCrypt.gensalt(4)));q.setString(4,"Supplemental TEST");q.setString(5,role.name());q.executeUpdate();}
        }
    }
    static String login(Role role){var r=core.login("supp"+role.ordinal(),PASSWORD);assertTrue(r.authResult().isSuccess());tokens.add(r.bearerToken());SessionContext.setCurrentUser(core.currentAccount(r.bearerToken()).account());return r.bearerToken();}
    @AfterEach void logout(){tokens.forEach(core::logout);tokens.clear();SessionContext.clear();}
    static void sql(String sql)throws Exception {try(var c=setup.getConnection();var q=c.createStatement()){q.execute(sql);}}
    static void home(String apartment,String household)throws Exception {
        sql("INSERT INTO apartments(so_can_ho,tang,dien_tich,trang_thai) VALUES('"+apartment+"',1,80,'DANG_O')");
        sql("INSERT INTO households(ma_ho,so_can_ho,ngay_nhan_nha) VALUES('"+household+"','"+apartment+"','2026-01-01')");
    }
    @Test void statisticsFactoryReadsNewResidentAndRefusesMissingLegacyProvenance()throws Exception {
        String token=login(Role.ADMIN);home("P4101","SUPP_STATS");
        var form=new ResidenceNewResidentForm(UUID.randomUUID().toString(),new ResidentForm("SUPP_STATS","New TEST Resident","1990-01-01",Gender.NAM,"001000004101",RelationToHead.CHU_HO,"2026-12-01"),ResidenceEventType.CHUYEN_DEN,"2026-12-01",null);
        var registered=operator.residence(token).register(form);assertTrue(registered.isSuccess(),registered.message());
        var service=com.bluemoon.controllers.ResidentStatisticsModule.createService(desktop);
        var filter=new ResidentStatisticsGateway.Filter("SUPP_STATS",null,null,null);
        var result=service.summarize(filter);assertEquals(ResidentStatisticsGateway.Outcome.SUCCESS,result.outcome());assertEquals(1,result.snapshot().count());
        assertEquals(registered.data().orElseThrow().maNhanKhau(),result.snapshot().residents().get(0).residentId());
        login(Role.ACCOUNTANT);assertEquals(ResidentStatisticsGateway.Outcome.SUCCESS,service.summarize(filter).outcome());
        home("P4102","SUPP_LEGACY");
        sql("INSERT INTO residents(ma_ho,ho_ten,ngay_sinh,gioi_tinh,quan_he_chu_ho,ngay_chuyen_den) VALUES('SUPP_LEGACY','Unverified TEST Legacy','1990-01-01','NAM','CHU_HO','2020-01-01')");
        // Even a filter for the verified household cannot hide incomplete global lifecycle data.
        result=service.summarize(filter);assertEquals(ResidentStatisticsGateway.Outcome.INCOMPLETE_DATA,result.outcome());assertNull(result.snapshot());
        login(Role.RESIDENT);assertEquals(ResidentStatisticsGateway.Outcome.DENIED,service.summarize(filter).outcome());
        SessionContext.clear();assertEquals(ResidentStatisticsGateway.Outcome.DENIED,service.summarize(filter).outcome());
    }
    @Test void contributionReportFactoryReadsExactAggregateAndDeniesResidentAndLogout()throws Exception {
        login(Role.ACCOUNTANT);home("P4103","SUPP_REPORT");var today=LocalDate.now(ZoneId.of("Asia/Bangkok"));
        var service=ContributionServiceImpl.create(desktop);
        assertTrue(service.createCampaign(new ContributionCampaign("SUPP_REPORT","TEST report",today.minusDays(1),today.plusDays(1))).isSuccess());
        assertTrue(service.record(new Contribution(UUID.randomUUID(),"SUPP_REPORT","SUPP_REPORT",new BigDecimal("5000"),today,"TEST payer","TEST")).isSuccess());
        var gateway=com.bluemoon.controllers.ContributionReportModule.createGateway(desktop);
        var filter=new ContributionReportGateway.Filter("SUPP_REPORT",today,today,"SUPP_REPORT");
        var result=gateway.summarizeCampaign(filter);assertEquals(ContributionReportGateway.Outcome.SUCCESS,result.outcome());
        assertEquals(1,result.report().transactionCount());assertEquals(0,new BigDecimal("5000").compareTo(result.report().totalAmountVnd()));
        assertEquals(1,result.report().details().size());assertEquals(1,result.report().contributingHouseholdCount());
        login(Role.ADMIN);assertEquals(ContributionReportGateway.Outcome.SUCCESS,gateway.summarizeCampaign(filter).outcome());
        login(Role.RESIDENT);assertEquals(ContributionReportGateway.Outcome.DENIED,gateway.summarizeCampaign(filter).outcome());
        SessionContext.clear();assertEquals(ContributionReportGateway.Outcome.DENIED,gateway.summarizeCampaign(filter).outcome());
    }
}
