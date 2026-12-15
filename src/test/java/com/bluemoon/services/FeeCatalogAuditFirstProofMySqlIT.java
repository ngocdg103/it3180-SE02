package com.bluemoon.services;

import com.bluemoon.config.*;
import com.bluemoon.models.*;
import com.bluemoon.services.CatalogExportJournal.*;
import java.nio.file.*;
import java.time.Clock;
import java.util.*;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

/** Counterexamples for the proposed reorder, NOT an implementation or an AC acceptance suite. */
@EnabledIfEnvironmentVariable(named="BLUEMOON_MYSQL_TEST",matches="1")
class FeeCatalogAuditFirstProofMySqlIT {
    @TempDir Path temp;
    @BeforeAll static void schema() throws Exception {FeeCatalogServiceMySqlIT.schema();}
    static Entry prepare(Path root,UUID id) throws Exception {
        var db=new DatabaseConnection(DatabaseConfig.load());
        var actor=new Account(210399,"audit-first-proof","TEST ONLY",Role.ACCOUNTANT);
        var bytes=FeeCatalogCsv.serialize(List.of(FeeCatalogCsvTest.priced("TEST ONLY")));
        var e=new Entry(id,actor,1,1,root.resolve("output.csv"),root.resolve(".bluemoon-catalog-"+id),CatalogExportJournal.hash(bytes),"",State.INTENT);
        try(var journal=new CatalogExportJournal(root.resolve("journal"))){
            journal.save(e);new CatalogExportAudit(db,Clock.systemUTC()).append(e,AuditOutcome.STARTED);
            CatalogExportJournal.privateDirectory(e.directory());CatalogExportJournal.writeNew(e.directory().resolve("request.owner"),id.toString().getBytes(java.nio.charset.StandardCharsets.US_ASCII));
            CatalogExportJournal.writeNew(e.stage(),bytes);e=e.identity(CatalogExportJournal.key(e.stage())).state(State.READY);journal.save(e);
        }
        return e;
    }
    static int success(UUID id) throws Exception {
        try(var c=new DatabaseConnection(DatabaseConfig.load()).getConnection();var q=c.prepareStatement("SELECT COUNT(*) FROM audit_logs WHERE action='FEE_CATALOG_EXPORT' AND object_id=? AND outcome='SUCCESS'")){
            q.setString(1,id.toString());try(var rows=q.executeQuery()){assertTrue(rows.next());return rows.getInt(1);}
        }
    }
    @Test void auditFirstThenTargetRaceLeavesImmutableFalseSuccess() throws Exception {
        var e=prepare(temp,UUID.randomUUID());var audit=new CatalogExportAudit(FeeCatalogServiceMySqlIT.db,Clock.systemUTC());
        assertFalse(Files.exists(e.target()));audit.append(e,AuditOutcome.SUCCESS);
        Files.writeString(e.target(),"OTHER WRITER SENTINEL");
        assertThrows(java.io.IOException.class,()->CatalogAtomicMove.move(e.stage(),e.target(),false));
        assertEquals("OTHER WRITER SENTINEL",Files.readString(e.target()));assertTrue(CatalogExportJournal.matches(e,e.stage()));assertEquals(1,success(e.id()));
        audit.append(e,AuditOutcome.FAILED);assertEquals(1,success(e.id()),"Appending FAILED cannot erase earlier published SUCCESS claim");
        System.out.println("AUDIT_FIRST_COUNTEREXAMPLE collision: stage intact, target sentinel preserved, SUCCESS=1 even after FAILED");
    }
    @Test void actualCrashAfterAuditCommitBeforeRenameSurvivesRestartAsFalseSuccess() throws Exception {
        UUID id=UUID.randomUUID();var java=Path.of(System.getProperty("java.home"),"bin","java.exe");
        var child=new ProcessBuilder(java.toString(),"-cp",System.getProperty("java.class.path"),FeeCatalogAuditFirstCrashChild.class.getName(),temp.toString(),id.toString())
            .redirectErrorStream(true).redirectOutput(temp.resolve("child.txt").toFile()).start();
        assertTrue(child.waitFor(30,TimeUnit.SECONDS));assertEquals(33,child.exitValue(),Files.readString(temp.resolve("child.txt")));
        Entry e;try(var journal=new CatalogExportJournal(temp.resolve("journal"))){e=journal.entries().get(0);}
        assertEquals(1,success(id));assertFalse(Files.exists(e.target()));assertTrue(CatalogExportJournal.matches(e,e.stage()));
        SessionContext.setCurrentUser(e.actor());
        try(var restarted=new FeeCatalogService(FeeCatalogServiceMySqlIT.db,temp.resolve("journal"))){
            var report=restarted.reconcile();assertEquals(FeeCatalogService.RecoveryState.FAILED,report.data().get(0).state());
            assertFalse(Files.exists(e.target()));assertEquals(1,success(id));
        }finally{SessionContext.clear();}
        System.out.println("AUDIT_FIRST_COUNTEREXAMPLE actual process halt: SUCCESS=1, no public file before/after recovery");
    }
}
