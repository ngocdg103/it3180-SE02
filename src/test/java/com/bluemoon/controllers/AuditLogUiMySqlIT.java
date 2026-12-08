package com.bluemoon.controllers;

import com.bluemoon.config.*;
import com.bluemoon.dao.*;
import com.bluemoon.models.*;
import com.bluemoon.services.*;
import javafx.scene.control.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import static org.junit.jupiter.api.Assertions.*;

@EnabledIfEnvironmentVariable(named="BLUEMOON_MYSQL_TEST",matches="1")
class AuditLogUiMySqlIT {
    static DatabaseConnection db;
    AuditLogController controller;
    @BeforeAll static void prepare() throws Exception {
        AuditLogControllerTest.toolkit();db=new DatabaseConnection(DatabaseConfig.load());
        try(var c=db.getConnection();var s=c.createStatement()){
            assertTrue(c.getCatalog().endsWith("_test"));
            var text=Files.readString(Path.of("database/migrations/us019_audit_log.sql")).replaceAll("(?m)^\\s*--.*$","");
            for(var q:text.split(";"))if(!q.isBlank())s.execute(q);
        }
    }
    @BeforeEach void seed() throws Exception {
        FeeCategorySessionFixture.use(Role.ADMIN);
        try(var c=db.getConnection();var s=c.createStatement()){
            s.execute("TRUNCATE audit_logs");c.setAutoCommit(false);
            for(int i=0;i<21;i++)new SessionAuditTrail().record(c,AuditAction.RESIDENT_UPDATE,Integer.toString(i),Map.of("ho_ten","Nguyễn Văn An","so_cccd","001099012345"),Map.of("gioi_tinh","NAM"));
            c.commit();
        }
        AuditLogControllerTest.fx(()->controller=new AuditLogController(new AuditServiceImpl(new AuditLogDAO(db),new RoleBasedAuthorizationService(null)),new RoleBasedAuthorizationService(null)));idle();
    }
    void idle() throws Exception {for(int i=0;i<200;i++){var done=new AtomicBoolean();AuditLogControllerTest.fx(()->done.set(!controller.busyProperty().get()));if(done.get())return;Thread.sleep(20);}fail("timeout");}
    @AfterEach void cleanup() throws Exception {if(controller!=null)AuditLogControllerTest.fx(controller::dispose);FeeCategorySessionFixture.use(null);}
    <T extends javafx.scene.Node>T node(String id){return (T)controller.view().lookup("#"+id);}
    @Test void realBackendPagesNewestFirstAndDisplaysOnlyRedactedPayload() throws Exception {
        AuditLogControllerTest.fx(()->{var t=this.<TableView<AuditEntry>>node("auditTable");assertEquals(20,t.getItems().size());assertEquals("20",t.getItems().get(0).objectId());
            t.getSelectionModel().selectFirst();var text=this.<TextArea>node("auditDetails").getText();assertTrue(text.contains("*********345"));assertFalse(text.contains("Nguyễn Văn An"));assertFalse(text.contains("001099012345"));this.<Button>node("auditPage2").fire();});idle();
        AuditLogControllerTest.fx(()->{var t=this.<TableView<AuditEntry>>node("auditTable");assertEquals(1,t.getItems().size());assertEquals("0",t.getItems().get(0).objectId());this.<TextField>node("auditUsername").setText("no-such-actor");this.<Button>node("auditFilter").fire();});idle();
        AuditLogControllerTest.fx(()->assertTrue(this.<TableView<?>>node("auditTable").getItems().isEmpty()));
    }
    @Test void roleChangeClearsAlreadyVisibleRowsAndBackendRefusesDirectRead() throws Exception {
        FeeCategorySessionFixture.use(Role.ACCOUNTANT);
        AuditLogControllerTest.fx(()->this.<Button>node("auditReload").fire());idle();
        AuditLogControllerTest.fx(()->assertTrue(this.<TableView<?>>node("auditTable").getItems().isEmpty()));
        assertThrows(AccessDeniedException.class,()->new AuditServiceImpl(new AuditLogDAO(db),new RoleBasedAuthorizationService(null)).search(AuditQuery.firstPage(null,null,null)));
    }
}
