package com.bluemoon.services;

import com.bluemoon.dao.FeeCatalogDAO;
import com.bluemoon.models.*;
import com.bluemoon.services.CatalogExportJournal.Entry;
import com.bluemoon.views.FeeCatalogGateway.*;
import java.io.IOException;
import java.nio.file.*;
import java.sql.SQLTimeoutException;
import java.time.Clock;
import java.util.*;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

/** CONFIRMED AC03 regression: deliberately red until a conforming protocol is approved/implemented. */
@EnabledIfEnvironmentVariable(named="BLUEMOON_MYSQL_TEST",matches="1")
class FeeCatalogAc03MySqlIT {
    static final AtomicLong IDS=new AtomicLong(210300);
    @TempDir Path temp;
    FeeCatalogServiceMySqlIT fixture;
    final java.util.concurrent.atomic.AtomicBoolean observedDuringPublish=new java.util.concurrent.atomic.AtomicBoolean();
    @BeforeAll static void schema() throws Exception {FeeCatalogServiceMySqlIT.schema();}
    @BeforeEach void setup() throws Exception {
        fixture=new FeeCatalogServiceMySqlIT();fixture.temp=temp;fixture.fixture();
        SessionContext.setCurrentUser(new Account(IDS.incrementAndGet(),"ac03-probe","TEST ONLY",Role.ACCOUNTANT));
    }
    @AfterEach void cleanup() throws Exception {
        try(var c=FeeCatalogServiceMySqlIT.db.getConnection();var s=c.createStatement()){s.execute("DROP TRIGGER IF EXISTS ac03_refuse_success");}
        fixture.cleanup();
    }
    FeeCatalogService create(String mode) {
        var real=new CatalogExportAudit(FeeCatalogServiceMySqlIT.db,Clock.systemUTC());
        FeeCatalogService.Audit audit=new FeeCatalogService.Audit(){
            public Set<UUID> unfinished(Account a)throws Exception{return real.unfinished(a);}
            public boolean hasStarted(Entry e)throws Exception{return real.hasStarted(e);}
            public void append(Entry e,AuditOutcome o)throws Exception{
                if(o==AuditOutcome.SUCCESS&&mode.equals("timeout"))throw new SQLTimeoutException("TEST final audit timeout");
                if(o==AuditOutcome.SUCCESS&&mode.equals("exception"))throw new IOException("TEST final audit exception");
                real.append(e,o);
            }
        };
        return fixture.service=new FeeCatalogService(new FeeCatalogDAO(FeeCatalogServiceMySqlIT.db),temp.resolve("journal"),audit,p->{},(from,to)->{CatalogAtomicMove.move(from,to,false);observedDuringPublish.set(Files.readAllBytes(to).length>0);});
    }
    void evidence(String mode,ExportRequest request,Outcome outcome,boolean observed) throws Exception {
        Entry entry;try(var j=new CatalogExportJournal(temp.resolve("journal"))){entry=j.entries().get(0);}
        int started=0,success=0;
        try(var c=FeeCatalogServiceMySqlIT.db.getConnection();var q=c.prepareStatement("SELECT outcome FROM audit_logs WHERE action='FEE_CATALOG_EXPORT' AND object_id=?")){
            q.setString(1,entry.id().toString());try(var rows=q.executeQuery()){while(rows.next()){if(rows.getString(1).equals("STARTED"))started++;if(rows.getString(1).equals("SUCCESS"))success++;}}
        }
        var facts="mode="+mode+" outcome="+outcome+" public_csv="+Files.exists(request.target())+" observed_before_audit_failure="+observed+" journal="+entry.state()+" STARTED="+started+" SUCCESS="+success;
        System.out.println("AC03_FACTS "+facts);
        String root=System.getenv("BLUEMOON_AC03_EVIDENCE");if(root!=null)Files.writeString(Path.of(root).resolve(mode+".txt"),facts+"\n");
        assertEquals(1,started);assertEquals(0,success);
    }
    void assertAuditFailureDoesNotPublish(String mode) throws Exception {
        var service=create(mode);
        // Observe the actual public path after rename, before SUCCESS, independently of the return value.
        var request=fixture.request(service,temp);
        var result=service.export(request);
        assertEquals(Outcome.SYSTEM_ERROR,result.outcome());assertTrue(observedDuringPublish.get());evidence(mode,request,result.outcome(),observedDuringPublish.get());
        assertFalse(Files.exists(request.target()),"CONFIRMED AC03: audit failure must never leave a public CSV");
    }
    @Test void realMysqlSuccessInsertFailureMustNotPublish() throws Exception {
        try(var c=FeeCatalogServiceMySqlIT.db.getConnection();var s=c.createStatement()){
            s.execute("CREATE TRIGGER ac03_refuse_success BEFORE INSERT ON audit_logs FOR EACH ROW BEGIN IF NEW.action='FEE_CATALOG_EXPORT' AND NEW.outcome='SUCCESS' THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='TEST final audit refused'; END IF; END");
        }
        assertAuditFailureDoesNotPublish("mysql-refusal");
    }
    @Test void finalAuditTimeoutMustNotPublish() throws Exception {assertAuditFailureDoesNotPublish("timeout");}
    @Test void finalAuditExceptionMustNotPublish() throws Exception {assertAuditFailureDoesNotPublish("exception");}
    @Test void restartRecoveryCannotUndoEarlierExposure() throws Exception {
        var s=create("exception");var request=fixture.request(s,temp);var result=s.export(request);
        assertEquals(Outcome.SYSTEM_ERROR,result.outcome());boolean exposed=Files.exists(request.target());evidence("before-restart",request,result.outcome(),exposed);s.close();
        try(var restarted=new FeeCatalogService(FeeCatalogServiceMySqlIT.db,temp.resolve("journal"))){
            var recovery=restarted.reconcile();assertEquals(Outcome.SUCCESS,recovery.outcome());assertEquals(FeeCatalogService.RecoveryState.COMPLETE,recovery.data().get(0).state());
            System.out.println("AC03_RECOVERY prior_public="+exposed+" now_public="+Files.exists(request.target())+" recovered="+recovery.data().get(0).state());
            assertFalse(exposed,"CONFIRMED AC03: later reconciliation cannot undo a file already observed before audit success");
        }
    }
}
