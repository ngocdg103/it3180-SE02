package com.bluemoon.services;

import com.bluemoon.dao.*;
import com.bluemoon.models.*;
import com.bluemoon.models.FeeCatalog.*;
import com.bluemoon.services.CatalogExportJournal.*;
import com.bluemoon.services.FeeCatalogService.*;
import com.bluemoon.views.FeeCatalogGateway.*;
import java.io.IOException;
import java.nio.file.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.atomic.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class FeeCatalogServiceTest {
    @TempDir Path temp;
    static final Filter FILTER=new Filter(FeeCatalogCsvTest.DAY,null,null);
    static final Snapshot SNAPSHOT=new Snapshot(FILTER,List.of(FeeCatalogCsvTest.priced("Phí 😀")));
    static class Repo implements FeeCatalogRepository {
        int reads,checks;boolean stale;
        public Snapshot preview(Filter filter){reads++;return SNAPSHOT;}
        public List<Row> selectedIfUnchanged(Snapshot preview,Collection<String> codes) throws StaleCatalogException {checks++;if(stale)throw new StaleCatalogException();return preview.select(codes);}
    }
    static class AuditLog implements Audit {
        final Map<UUID,Set<AuditOutcome>> saved=new LinkedHashMap<>();
        AuditOutcome failBefore,failAfter;
        public boolean hasStarted(Entry e){return saved.getOrDefault(e.id(),Set.of()).contains(AuditOutcome.STARTED);}
        public Set<UUID> unfinished(Account viewer){var ids=new HashSet<UUID>();saved.forEach((id,values)->{if(values.contains(AuditOutcome.STARTED)&&!values.contains(AuditOutcome.SUCCESS)&&!values.contains(AuditOutcome.FAILED))ids.add(id);});return ids;}
        public void append(Entry e,AuditOutcome outcome) throws Exception {
            if(failBefore==outcome)throw new IOException("private audit secret");
            if(outcome==AuditOutcome.STARTED&&!saved.getOrDefault(e.id(),Set.of()).contains(outcome))assertFalse(Files.exists(e.stage()));
            if(outcome==AuditOutcome.SUCCESS)assertTrue(Files.exists(e.target()));
            saved.computeIfAbsent(e.id(),id->EnumSet.noneOf(AuditOutcome.class)).add(outcome);
            if(failAfter==outcome)throw new IOException("commit acknowledgement lost");
        }
        Set<AuditOutcome> outcomes(){var set=EnumSet.noneOf(AuditOutcome.class);saved.values().forEach(set::addAll);return set;}
    }
    Repo repo;AuditLog audit;FeeCatalogService service;
    @BeforeEach void setup(){FeeCategorySessionFixture.use(Role.ACCOUNTANT);repo=new Repo();audit=new AuditLog();}
    @AfterEach void cleanup(){if(service!=null)service.close();SessionContext.clear();}
    FeeCatalogService create(Path root,Faults faults){return create(root,faults,(from,to)->CatalogAtomicMove.move(from,to,false));}
    FeeCatalogService create(Path root,Faults faults,Publisher publisher){return service=new FeeCatalogService(repo,root.resolve("journal"),audit,faults,publisher);}
    ExportRequest request(FeeCatalogService s,Path root){var preview=s.preview(FILTER);assertEquals(Outcome.SUCCESS,preview.outcome());return new ExportRequest(preview.data().token(),List.of("A"),new Metadata("private recipient","private purpose"),root.resolve("report.csv"));}
    @Test void bothStaffRolesUseRealBytesAndOneUseToken() throws Exception {
        for(var role:List.of(Role.ADMIN,Role.ACCOUNTANT)){
            Path root=Files.createDirectory(temp.resolve(role.name()));FeeCategorySessionFixture.use(role);var s=create(root,p->{});var r=request(s,root);
            assertEquals(Outcome.SUCCESS,s.export(r).outcome());assertArrayEquals(FeeCatalogCsv.serialize(SNAPSHOT.rows()),Files.readAllBytes(r.target()));
            assertEquals(Outcome.STALE_PREVIEW,s.export(r).outcome());assertEquals(Set.of(AuditOutcome.STARTED,AuditOutcome.SUCCESS),audit.outcomes());s.close();
        }assertEquals(2,repo.checks);
    }
    @Test void denyBeforeRepositoryJournalAuditAndFilesForResidentOrNoSession(){
        for(Role role:new Role[]{Role.RESIDENT,null}){FeeCategorySessionFixture.use(role);var s=create(temp,p->{});assertEquals(Outcome.DENIED,s.preview(FILTER).outcome());assertEquals(Outcome.DENIED,s.export(null).outcome());assertEquals(Outcome.DENIED,s.reconcile().outcome());assertFalse(Files.exists(temp.resolve("journal")));s.close();}
        assertEquals(0,repo.reads);assertEquals(0,repo.checks);assertTrue(audit.saved.isEmpty());
    }
    @Test void staleGuessedRevokedAndReloggedTokensCannotPublish(){
        var s=create(temp,p->{});var r=request(s,temp);repo.stale=true;assertEquals(Outcome.STALE_PREVIEW,s.export(r).outcome());assertFalse(Files.exists(r.target()));assertTrue(audit.saved.isEmpty());
        repo.stale=false;var second=request(s,temp);s.discardPreview(second.previewToken());assertEquals(Outcome.STALE_PREVIEW,s.export(second).outcome());
        var third=request(s,temp);FeeCategorySessionFixture.use(Role.ACCOUNTANT);assertEquals(Outcome.DENIED,s.export(third).outcome());
    }
    @Test void missingSelectionIsAtomicAndExistingTargetNeverOverwritten() throws Exception {
        var s=create(temp,p->{});var r=request(s,temp);
        assertEquals(Outcome.NOT_FOUND,s.export(new ExportRequest(r.previewToken(),List.of("A","NO_SUCH"),r.metadata(),r.target())).outcome());assertTrue(audit.saved.isEmpty());
        var second=request(s,temp);Files.writeString(second.target(),"existing");assertEquals(Outcome.SYSTEM_ERROR,s.export(second).outcome());assertEquals("existing",Files.readString(second.target()));assertEquals(0,repo.checks);
    }
    @Test void initialAuditFailureCreatesNoStageAndRecoveryFailsWithoutPublishing() throws Exception {
        var s=create(temp,p->{});var r=request(s,temp);audit.failBefore=AuditOutcome.STARTED;
        assertEquals(Outcome.SYSTEM_ERROR,s.export(r).outcome());assertFalse(Files.exists(r.target()));assertTrue(audit.saved.isEmpty());
        try(var j=new CatalogExportJournal(temp.resolve("journal"))){var entry=j.entries().get(0);assertEquals(State.INTENT,entry.state());assertFalse(Files.exists(entry.directory()));}
        audit.failBefore=null;assertEquals(RecoveryState.FAILED,s.reconcile().data().get(0).state());assertEquals(Set.of(AuditOutcome.STARTED,AuditOutcome.FAILED),audit.outcomes());
    }
    static final class Crash extends Error { }
    @Test void everyCrashWindowRecoversOrReportsUncertaintyNeverRepublishes() throws Exception {
        for(var point:Point.values()){
            Path root=Files.createDirectory(temp.resolve(point.name()));audit=new AuditLog();
            var s=create(root,p->{if(p==point)throw new Crash();});var r=request(s,root);assertThrows(Crash.class,()->s.export(r));s.close();
            var recovered=create(root,p->{});var result=recovered.reconcile();assertEquals(Outcome.SUCCESS,result.outcome());
            boolean afterRename=point.ordinal()>=Point.AFTER_RENAME.ordinal();
            if(point==Point.BEFORE_INTENT)assertTrue(result.data().isEmpty());
            else assertEquals(afterRename?RecoveryState.COMPLETE:RecoveryState.FAILED,result.data().get(0).state(),point.name());
            assertEquals(afterRename,Files.exists(r.target()),point.name());
            if(afterRename){assertArrayEquals(FeeCatalogCsv.serialize(SNAPSHOT.rows()),Files.readAllBytes(r.target()));assertTrue(audit.outcomes().contains(AuditOutcome.SUCCESS));}
            else assertFalse(audit.outcomes().contains(AuditOutcome.SUCCESS));
            assertEquals(result,recovered.reconcile());recovered.close();
        }
    }
    @Test void everyIoFailureWindowReturnsSystemErrorAndNeverDeletesPublishedFile() throws Exception {
        for(var point:Point.values()){
            Path root=Files.createDirectory(temp.resolve(point.name()));audit=new AuditLog();var s=create(root,p->{if(p==point)throw new IOException("secret full path");});var r=request(s,root);
            assertEquals(Outcome.SYSTEM_ERROR,s.export(r).outcome(),point.name());assertEquals(point.ordinal()>=Point.AFTER_RENAME.ordinal(),Files.exists(r.target()),point.name());
            assertEquals(Outcome.SUCCESS,s.reconcile().outcome());s.close();
        }
    }
    @Test void finalAuditFailureAndCommitAckLossRetainPublishedFileAndRetryAuditIdempotently() throws Exception {
        for(boolean after:new boolean[]{false,true}){
            Path root=Files.createDirectory(temp.resolve(after?"after":"before"));audit=new AuditLog();if(after)audit.failAfter=AuditOutcome.SUCCESS;else audit.failBefore=AuditOutcome.SUCCESS;
            var s=create(root,p->{});var r=request(s,root);assertEquals(Outcome.SYSTEM_ERROR,s.export(r).outcome());assertTrue(Files.exists(r.target()));
            audit.failAfter=null;audit.failBefore=null;assertEquals(RecoveryState.COMPLETE,s.reconcile().data().get(0).state());assertEquals(1,audit.saved.size());assertEquals(Set.of(AuditOutcome.STARTED,AuditOutcome.SUCCESS),audit.outcomes());s.close();
        }
    }
    @Test void targetRaceAndUnsupportedAtomicRenameFailClosed() throws Exception {
        var s=create(temp,p->{},(from,to)->{Files.writeString(to,"other writer");CatalogAtomicMove.move(from,to,false);});var r=request(s,temp);
        assertEquals(Outcome.SYSTEM_ERROR,s.export(r).outcome());assertEquals("other writer",Files.readString(r.target()));assertEquals(RecoveryState.FAILED,s.reconcile().data().get(0).state());assertEquals("other writer",Files.readString(r.target()));assertFalse(audit.outcomes().contains(AuditOutcome.SUCCESS));s.close();
        Path root=Files.createDirectory(temp.resolve("unsupported"));audit=new AuditLog();s=create(root,p->{},(from,to)->{throw new AtomicMoveNotSupportedException("stage","target","test");});
        assertEquals(Outcome.SYSTEM_ERROR,s.export(request(s,root)).outcome());assertEquals(RecoveryState.FAILED,s.reconcile().data().get(0).state());
    }
    @Test void sameBytesDifferentIdentityOrDisappearedPublishedFileStayUnknown() throws Exception {
        var s=create(temp,p->{},(from,to)->{Files.copy(from,to);Files.delete(from);throw new IOException("unknown rename result");});var r=request(s,temp);
        assertEquals(Outcome.SYSTEM_ERROR,s.export(r).outcome());assertEquals(Outcome.SYSTEM_ERROR,s.reconcile().outcome());assertEquals(RecoveryState.NEEDS_RECONCILIATION,s.reconcile().data().get(0).state());assertTrue(Files.exists(r.target()));assertFalse(audit.outcomes().contains(AuditOutcome.SUCCESS));
        var retry=request(s,temp);assertEquals(Outcome.SYSTEM_ERROR,s.export(retry).outcome());s.close();
        Path root=Files.createDirectory(temp.resolve("deleted"));audit=new AuditLog();s=create(root,p->{if(p==Point.AFTER_RENAME)throw new Crash();});var second=request(s,root);final var current=s;assertThrows(Crash.class,()->current.export(second));Files.delete(second.target());
        assertEquals(RecoveryState.NEEDS_RECONCILIATION,s.reconcile().data().get(0).state());assertFalse(audit.outcomes().contains(AuditOutcome.SUCCESS));
    }
    @Test void logoutOrCloseImmediatelyBeforeRenamePreventsPublish() throws Exception {
        var s=create(temp,p->{if(p==Point.BEFORE_RENAME)FeeCategorySessionFixture.use(Role.ACCOUNTANT);});var r=request(s,temp);
        assertEquals(Outcome.SYSTEM_ERROR,s.export(r).outcome());assertFalse(Files.exists(r.target()));assertEquals(Outcome.DENIED,s.reconcile().outcome());s.close();
        var reopened=create(temp,p->{});assertEquals(RecoveryState.FAILED,reopened.reconcile().data().get(0).state());reopened.close();
        Path root=Files.createDirectory(temp.resolve("close"));var ref=new AtomicReference<FeeCatalogService>();s=create(root,p->{if(p==Point.BEFORE_RENAME)ref.get().close();});ref.set(s);var second=request(s,root);assertEquals(Outcome.SYSTEM_ERROR,s.export(second).outcome());assertFalse(Files.exists(second.target()));
    }
    @Test void auditFailureAfterPublishAndLogoutDoesNotAttributeToNextActor() throws Exception {
        var s=create(temp,p->{if(p==Point.AFTER_RENAME)FeeCategorySessionFixture.use(Role.ADMIN);});var r=request(s,temp);
        assertEquals(Outcome.SYSTEM_ERROR,s.export(r).outcome());assertTrue(Files.exists(r.target()));
        try(var journal=new CatalogExportJournal(temp.resolve("journal"))){assertEquals(Role.ACCOUNTANT,journal.entries().get(0).actor().role());}
    }
    @Test void intentCommitAckLossAndMissingAuditEvidenceDoNotInventPublication() throws Exception {
        var s=create(temp,p->{});audit.failAfter=AuditOutcome.STARTED;var r=request(s,temp);
        assertEquals(Outcome.SYSTEM_ERROR,s.export(r).outcome());assertFalse(Files.exists(r.target()));audit.failAfter=null;
        assertEquals(RecoveryState.FAILED,s.reconcile().data().get(0).state());s.close();
        Path root=Files.createDirectory(temp.resolve("lost-audit"));audit=new AuditLog();s=create(root,p->{if(p==Point.AFTER_RENAME)throw new Crash();});var second=request(s,root);final var current=s;
        assertThrows(Crash.class,()->current.export(second));audit.saved.clear();
        assertEquals(RecoveryState.NEEDS_RECONCILIATION,s.reconcile().data().get(0).state());assertTrue(Files.exists(second.target()));assertTrue(audit.saved.isEmpty());
    }
    @Test void privateStageAndTamperedPayloadNeverPublishOrDeleteUnknownFiles() throws Exception {
        Path root=Files.createDirectory(temp.resolve("tamper"));
        var stages=new AtomicReference<Path>();
        var s=create(root,p->{if(p==Point.AFTER_STAGE_WRITE){try(var children=Files.newDirectoryStream(root,".bluemoon-catalog-*")){for(var directory:children){CatalogExportJournal.requirePrivate(directory);stages.set(directory.resolve("payload.part"));}}}
            if(p==Point.AFTER_READY)Files.writeString(stages.get(),"changed payload");});
        var r=request(s,root);assertEquals(Outcome.SYSTEM_ERROR,s.export(r).outcome());assertFalse(Files.exists(r.target()));assertEquals(RecoveryState.NEEDS_RECONCILIATION,s.reconcile().data().get(0).state());assertFalse(audit.outcomes().contains(AuditOutcome.SUCCESS));
    }
    @Test void directFxCallsCannotPerformJdbcAuditOrFileIo() throws Exception {
        FeeCatalogUiTest.toolkit();var s=create(temp,p->{});
        FeeCatalogUiTest.fx(()->{assertEquals(Outcome.SYSTEM_ERROR,s.preview(FILTER).outcome());assertEquals(Outcome.SYSTEM_ERROR,s.export(null).outcome());assertEquals(Outcome.SYSTEM_ERROR,s.reconcile().outcome());});
        assertEquals(0,repo.reads);assertEquals(0,repo.checks);assertTrue(audit.saved.isEmpty());assertFalse(Files.exists(temp.resolve("journal")));
    }
    @Test void lostJournalWithUnfinishedAuditIsUnknownAndBlocksFreshDestination() throws Exception {
        var s=create(temp,p->{if(p==Point.AFTER_RENAME)throw new Crash();});var r=request(s,temp);assertThrows(Crash.class,()->s.export(r));
        try(var paths=Files.newDirectoryStream(temp.resolve("journal"),"*.request")){for(var path:paths)Files.delete(path);}
        var report=s.reconcile();assertEquals(Outcome.SYSTEM_ERROR,report.outcome());assertEquals(RecoveryState.NEEDS_RECONCILIATION,report.data().get(0).state());assertTrue(Files.exists(r.target()));
        var next=request(s,temp);var other=new ExportRequest(next.previewToken(),next.codes(),next.metadata(),temp.resolve("other.csv"));assertEquals(Outcome.SYSTEM_ERROR,s.export(other).outcome());assertFalse(Files.exists(other.target()));
    }
    @Test void laterPreviewRevokesOldTokenAndLateJdbcResponseCannotResurrectIt() throws Exception {
        var entered=new java.util.concurrent.CountDownLatch(1);var release=new java.util.concurrent.CountDownLatch(1);
        var reads=new AtomicInteger();
        FeeCatalogRepository delayed=new FeeCatalogRepository(){
            public Snapshot preview(Filter f){if(reads.incrementAndGet()==1){entered.countDown();try{assertTrue(release.await(10,java.util.concurrent.TimeUnit.SECONDS));}catch(InterruptedException e){Thread.currentThread().interrupt();throw new IllegalStateException(e);}}return SNAPSHOT;}
            public List<Row> selectedIfUnchanged(Snapshot s,Collection<String> codes){return s.select(codes);}
        };
        service=new FeeCatalogService(delayed,temp.resolve("journal"),audit,p->{},(from,to)->CatalogAtomicMove.move(from,to,false));
        var executor=java.util.concurrent.Executors.newSingleThreadExecutor();
        try{
            var first=executor.submit(()->service.preview(FILTER));assertTrue(entered.await(10,java.util.concurrent.TimeUnit.SECONDS));
            var latest=service.preview(FILTER);assertEquals(Outcome.SUCCESS,latest.outcome());release.countDown();
            assertEquals(Outcome.STALE_PREVIEW,first.get(10,java.util.concurrent.TimeUnit.SECONDS).outcome());
            var newer=service.preview(FILTER);assertEquals(Outcome.SUCCESS,newer.outcome());
            var old=new ExportRequest(latest.data().token(),List.of("A"),new Metadata("recipient","purpose"),temp.resolve("old.csv"));
            assertEquals(Outcome.STALE_PREVIEW,service.export(old).outcome());assertFalse(Files.exists(old.target()));assertTrue(audit.saved.isEmpty());
        }finally{release.countDown();executor.shutdownNow();}
    }
    @Test void permissionAndDiskFailureAtNativePublishNeverReportSuccess() throws Exception {
        for(boolean permission:new boolean[]{true,false}){
            Path root=Files.createDirectory(temp.resolve(permission?"permission":"disk"));audit=new AuditLog();
            var s=create(root,p->{},(from,to)->{if(permission)throw new AccessDeniedException("private target");throw new FileSystemException("private target",null,"Injected disk failure");});
            var r=request(s,root);assertEquals(Outcome.SYSTEM_ERROR,s.export(r).outcome());assertFalse(Files.exists(r.target()));
            assertFalse(audit.outcomes().contains(AuditOutcome.SUCCESS));assertEquals(RecoveryState.FAILED,s.reconcile().data().get(0).state());s.close();
        }
    }
    @Test void randomAndForeignServiceTokensAreRejectedBeforeRevalidationAuditOrFilesystem(){
        var s=create(temp,p->{});var valid=request(s,temp);
        var guessed=new ExportRequest(UUID.randomUUID(),valid.codes(),valid.metadata(),valid.target());
        assertEquals(Outcome.STALE_PREVIEW,s.export(guessed).outcome());
        try(var other=new FeeCatalogService(repo,temp.resolve("other-journal"),audit,p->{},(from,to)->CatalogAtomicMove.move(from,to,false))){assertEquals(Outcome.STALE_PREVIEW,other.export(valid).outcome());}
        assertEquals(0,repo.checks);assertTrue(audit.saved.isEmpty());assertFalse(Files.exists(temp.resolve("journal")));assertFalse(Files.exists(temp.resolve("other-journal")));
    }
}
