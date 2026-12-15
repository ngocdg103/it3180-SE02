package com.bluemoon.services;

import com.bluemoon.config.*;
import com.bluemoon.dao.*;
import com.bluemoon.models.*;
import com.bluemoon.services.ManagedFeeCatalogExportPrototype.*;
import com.bluemoon.views.FeeCatalogGateway.*;
import java.io.IOException;
import java.lang.reflect.*;
import java.nio.file.*;
import java.sql.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

@EnabledIfEnvironmentVariable(named="BLUEMOON_MYSQL_TEST",matches="1")
class ManagedFeeCatalogExportPrototypeMySqlIT {
    static DatabaseConnection db;
    static final int CAP=4*1024*1024; // Prototype parameter, not a confirmed business limit.
    @TempDir Path temp;
    FeeCatalogServiceMySqlIT fixture;
    @BeforeAll static void schema() throws Exception {
        FeeCatalogServiceMySqlIT.schema();db=FeeCatalogServiceMySqlIT.db;
        sql("CREATE TABLE fee_catalog_export_prototype(request_id CHAR(36) PRIMARY KEY,actor_user_id BIGINT NOT NULL,session_key VARCHAR(80) NOT NULL,state ENUM('STAGING','COMMITTED') NOT NULL,row_count INT NOT NULL,byte_count INT NOT NULL,digest CHAR(64) NOT NULL,fingerprint CHAR(64) NOT NULL,csv_bytes MEDIUMBLOB NOT NULL,created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP) ENGINE=InnoDB");
    }
    static void sql(String text) throws Exception {try(var c=db.getConnection();var s=c.createStatement()){s.execute(text);}}
    @BeforeEach void setup() throws Exception {fixture=new FeeCatalogServiceMySqlIT();fixture.temp=temp;fixture.fixture();}
    @AfterEach void clean() throws Exception {sql("DROP TRIGGER IF EXISTS managed_refuse_success");sql("DROP TRIGGER IF EXISTS managed_refuse_artifact");fixture.cleanup();}
    ManagedFeeCatalogExportPrototype create(Faults faults){return create(db::getConnection,CAP,faults);}
    ManagedFeeCatalogExportPrototype create(Connections connections,int cap,Faults faults){return new ManagedFeeCatalogExportPrototype(connections,new FeeCatalogDAO(db),cap,faults);}
    static Request request(ManagedFeeCatalogExportPrototype s,UUID id){var p=s.preview(FeeCatalogServiceMySqlIT.FILTER);assertEquals(Outcome.SUCCESS,p.outcome());return new Request(id,p.data().token(),List.of("SVC_A","SVC_M","SVC_V"),new com.bluemoon.models.FeeCatalog.Metadata("PRIVATE_RECIPIENT","PRIVATE_PURPOSE"));}
    static int count(String table,UUID id) throws Exception {
        String where=table.equals("audit_logs")?"action='FEE_CATALOG_EXPORT' AND object_id=? AND outcome='SUCCESS'":"request_id=?";
        try(var c=db.getConnection();var q=c.prepareStatement("SELECT COUNT(*) FROM "+table+" WHERE "+where)){q.setString(1,id.toString());try(var rows=q.executeQuery()){assertTrue(rows.next());return rows.getInt(1);}}
    }
    static void neither(UUID id) throws Exception {assertEquals(0,count("fee_catalog_export_prototype",id));assertEquals(0,count("audit_logs",id));}
    static void both(UUID id) throws Exception {assertEquals(1,count("fee_catalog_export_prototype",id));assertEquals(1,count("audit_logs",id));}
    @Test void rolesPreviewExportDownloadUseExactCsvAndOneCommonCommit() throws Exception {
        var before=FeeCatalogServiceMySqlIT.business();
        for(var role:List.of(Role.ADMIN,Role.ACCOUNTANT)){
            FeeCategorySessionFixture.use(role);try(var s=create(p->{})){
                var r=request(s,UUID.randomUUID());var receipt=s.export(r);assertEquals(Outcome.SUCCESS,receipt.outcome());both(r.requestId());
                var download=s.download(r.requestId());assertEquals(Outcome.SUCCESS,download.outcome());
                var expected=FeeCatalogCsv.serialize(new FeeCatalogDAO(db).preview(FeeCatalogServiceMySqlIT.FILTER).rows());assertArrayEquals(expected,download.data().bytes());
                var copy=download.data().bytes();copy[0]=0;assertArrayEquals(expected,download.data().bytes());
                try(var c=db.getConnection();var q=c.prepareStatement("SELECT after_data FROM audit_logs WHERE object_id=? AND outcome='SUCCESS'")){
                    q.setString(1,r.requestId().toString());try(var rows=q.executeQuery()){assertTrue(rows.next());var json=rows.getString(1);assertTrue(json.contains("COMMITTED"));assertFalse(json.contains("PRIVATE_"));assertFalse(json.contains("Phí"));}
                }
            }
        }
        assertEquals(before,FeeCatalogServiceMySqlIT.business());try(var files=Files.list(temp)){assertEquals(0,files.count(),"Prototype creates no filesystem CSV or staging path");}
    }
    @Test void realSuccessAuditInsertFailureRollsBackArtifactAndNeverExposesBytes() throws Exception {
        sql("CREATE TRIGGER managed_refuse_success BEFORE INSERT ON audit_logs FOR EACH ROW BEGIN IF NEW.action='FEE_CATALOG_EXPORT' AND NEW.outcome='SUCCESS' THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='TEST audit refused'; END IF; END");
        try(var s=create(p->{})){var r=request(s,UUID.randomUUID());assertEquals(Outcome.SYSTEM_ERROR,s.export(r).outcome());neither(r.requestId());assertEquals(Outcome.NOT_FOUND,s.download(r.requestId()).outcome());}
    }
    @Test void realArtifactInsertFailureLeavesNoSuccessAuditOrArtifact() throws Exception {
        sql("CREATE TRIGGER managed_refuse_artifact BEFORE INSERT ON fee_catalog_export_prototype FOR EACH ROW SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='TEST artifact refused'");
        try(var s=create(p->{})){var r=request(s,UUID.randomUUID());assertEquals(Outcome.SYSTEM_ERROR,s.export(r).outcome());neither(r.requestId());assertEquals(Outcome.NOT_FOUND,s.download(r.requestId()).outcome());}
    }
    @Test void eachPrecommitExceptionOrTimeoutHasNoObservableArtifactOrSuccess() throws Exception {
        for(var point:List.of(Point.AFTER_STARTED,Point.AFTER_ARTIFACT,Point.AFTER_SUCCESS,Point.BEFORE_COMMIT))for(boolean timeout:new boolean[]{false,true}){
            try(var s=create(p->{if(p==point){if(timeout)throw new SQLTimeoutException("TEST timeout");throw new IOException("TEST exception");}})){
                var r=request(s,UUID.randomUUID());assertEquals(Outcome.SYSTEM_ERROR,s.export(r).outcome());neither(r.requestId());assertEquals(Outcome.NOT_FOUND,s.download(r.requestId()).outcome());
            }
        }
    }
    @Test void independentReadCannotSeeArtifactOrSuccessInsideUncommittedTransaction() throws Exception {
        var id=UUID.randomUUID();var checked=new AtomicInteger();
        try(var s=create(p->{if(p==Point.AFTER_ARTIFACT||p==Point.AFTER_SUCCESS||p==Point.BEFORE_COMMIT){neither(id);checked.incrementAndGet();}})){
            var r=request(s,id);assertEquals(Outcome.SUCCESS,s.export(r).outcome());assertEquals(3,checked.get());both(id);
        }
    }
    static Connection commitFault(boolean after) throws SQLException {
        var real=db.getConnection();return (Connection)Proxy.newProxyInstance(Connection.class.getClassLoader(),new Class<?>[]{Connection.class},(proxy,method,args)->{
            if(method.getName().equals("commit")){if(after)real.commit();throw new SQLException(after?"TEST commit reply lost":"TEST commit refused");}
            try{return method.invoke(real,args);}catch(InvocationTargetException e){throw e.getCause();}
        });
    }
    @Test void commitFailureAndLostCommitReplyNeverReturnSuccessAndResolveActualState() throws Exception {
        for(boolean after:new boolean[]{false,true}){
            UUID id=UUID.randomUUID();try(var s=create(()->commitFault(after),CAP,p->{})){
                var r=request(s,id);assertEquals(Outcome.SYSTEM_ERROR,s.export(r).outcome());
            }
            try(var reader=create(p->{})){
                if(after){both(id);assertEquals(Outcome.SUCCESS,reader.resolve(id).outcome());assertEquals(Outcome.SUCCESS,reader.download(id).outcome());}
                else{neither(id);assertEquals(Outcome.SYSTEM_ERROR,reader.resolve(id).outcome());assertEquals(Outcome.NOT_FOUND,reader.download(id).outcome());}
            }
        }
    }
    @Test void retryIdempotencyReturnsSameArtifactAndRejectsDifferentSelection() throws Exception {
        UUID id=UUID.randomUUID();try(var s=create(p->{if(p==Point.AFTER_COMMIT)throw new IOException("TEST reply lost");})){
            assertEquals(Outcome.SYSTEM_ERROR,s.export(request(s,id)).outcome());both(id);
        }
        try(var retry=create(p->{})){
            var r=request(retry,id);assertEquals(Outcome.SUCCESS,retry.export(r).outcome());both(id);
            var next=request(retry,id);var different=new Request(id,next.previewToken(),List.of("SVC_A"),next.metadata());assertEquals(Outcome.VALIDATION_ERROR,retry.export(different).outcome());both(id);
        }
    }
    @Test void concurrentSameIdFromTwoInstancesCommitsOnlyOneArtifactAndSuccess() throws Exception {
        var pool=Executors.newFixedThreadPool(2);UUID id=UUID.randomUUID();
        try(var a=create(p->{});var b=create(p->{})){
            var ra=request(a,id);var rb=request(b,id);var fa=pool.submit(()->a.export(ra));var fb=pool.submit(()->b.export(rb));
            assertEquals(Outcome.SUCCESS,fa.get(20,TimeUnit.SECONDS).outcome());assertEquals(Outcome.SUCCESS,fb.get(20,TimeUnit.SECONDS).outcome());both(id);
        }finally{pool.shutdownNow();}
    }
    @Test void logoutBeforeCommitRollsBackAndNewLoginCannotReadOldSessionArtifact() throws Exception {
        try(var s=create(p->{if(p==Point.BEFORE_COMMIT)FeeCategorySessionFixture.use(Role.ACCOUNTANT);})){
            var r=request(s,UUID.randomUUID());assertEquals(Outcome.DENIED,s.export(r).outcome());neither(r.requestId());assertEquals(Outcome.DENIED,s.download(r.requestId()).outcome());
        }
        UUID id=UUID.randomUUID();try(var s=create(p->{})){assertEquals(Outcome.SUCCESS,s.export(request(s,id)).outcome());}
        FeeCategorySessionFixture.use(Role.ACCOUNTANT);try(var relogged=create(p->{})){assertEquals(Outcome.NOT_FOUND,relogged.download(id).outcome());}
    }
    @Test void directDeniedRolesPerformNoJdbcAndNoRepositoryAccess() throws Exception {
        for(Role role:new Role[]{Role.RESIDENT,null}){
            FeeCategorySessionFixture.use(role);var accesses=new AtomicInteger();
            FeeCatalogRepository repo=new FeeCatalogRepository(){public com.bluemoon.models.FeeCatalog.Snapshot preview(com.bluemoon.models.FeeCatalog.Filter f){fail("Repository reached");return null;}public List<com.bluemoon.models.FeeCatalog.Row> selectedIfUnchanged(com.bluemoon.models.FeeCatalog.Snapshot s,Collection<String> c){fail("Repository reached");return null;}};
            try(var denied=new ManagedFeeCatalogExportPrototype(()->{accesses.incrementAndGet();return db.getConnection();},repo,CAP,p->{})){
                assertEquals(Outcome.DENIED,denied.preview(FeeCatalogServiceMySqlIT.FILTER).outcome());assertEquals(Outcome.DENIED,denied.export(null).outcome());assertEquals(Outcome.DENIED,denied.resolve(UUID.randomUUID()).outcome());assertEquals(Outcome.DENIED,denied.download(UUID.randomUUID()).outcome());assertEquals(0,accesses.get());
            }
        }
    }
    @Test void downloadErrorIsNotExportDeliverySuccessAndLogoutCannotLeakReturnedBytes() throws Exception {
        UUID id=UUID.randomUUID();try(var s=create(p->{})){assertEquals(Outcome.SUCCESS,s.export(request(s,id)).outcome());}
        try(var broken=create(p->{if(p==Point.BEFORE_DOWNLOAD_RETURN)throw new IOException("TEST stream failure");})){
            var result=broken.download(id);assertEquals(Outcome.SYSTEM_ERROR,result.outcome());assertNull(result.data());both(id);
        }
        try(var revoked=create(p->{if(p==Point.BEFORE_DOWNLOAD_RETURN)SessionContext.clear();})){
            var result=revoked.download(id);assertEquals(Outcome.DENIED,result.outcome());assertNull(result.data());both(id);
        }
    }
    @Test void capacityIntegrityAndMissingAuditGateFailClosed() throws Exception {
        try(var tiny=create(db::getConnection,1,p->{})){var r=request(tiny,UUID.randomUUID());assertEquals(Outcome.VALIDATION_ERROR,tiny.export(r).outcome());neither(r.requestId());}
        UUID id=UUID.randomUUID();try(var s=create(p->{})){
            assertEquals(Outcome.SUCCESS,s.export(request(s,id)).outcome());
            UUID orphan=UUID.randomUUID();sql("INSERT INTO fee_catalog_export_prototype SELECT '"+orphan+"',actor_user_id,session_key,state,row_count,byte_count,digest,fingerprint,csv_bytes,created_at FROM fee_catalog_export_prototype WHERE request_id='"+id+"'");
            assertEquals(Outcome.NOT_FOUND,s.download(orphan).outcome());
            sql("UPDATE fee_catalog_export_prototype SET csv_bytes='damaged' WHERE request_id='"+id+"'");assertEquals(Outcome.SYSTEM_ERROR,s.download(id).outcome());
        }
    }
    @Test void actualCrashesBeforeAfterEveryCommitCheckpointHaveAtomicArtifactAuditState() throws Exception {
        for(var point:List.of(Point.AFTER_STARTED,Point.AFTER_ARTIFACT,Point.AFTER_SUCCESS,Point.BEFORE_COMMIT,Point.AFTER_COMMIT)){
            UUID id=UUID.randomUUID();var java=Path.of(System.getProperty("java.home"),"bin","java.exe");Path log=temp.resolve(point+".txt");
            var child=new ProcessBuilder(java.toString(),"-cp",System.getProperty("java.class.path"),ManagedFeeCatalogExportCrashChild.class.getName(),id.toString(),point.name())
                .redirectErrorStream(true).redirectOutput(log.toFile()).start();assertTrue(child.waitFor(30,TimeUnit.SECONDS));assertEquals(44,child.exitValue(),Files.readString(log));
            if(point==Point.AFTER_COMMIT)both(id);else neither(id);
            // A parent/new-process session cannot acquire the crashed process's artifact capability.
            try(var restarted=create(p->{})){assertEquals(Outcome.NOT_FOUND,restarted.download(id).outcome());}
        }
    }
    @Test void staleRandomAndMissingSelectionDoNotCreateArtifactsOrSuccess() throws Exception {
        try(var s=create(p->{})){
            var r=request(s,UUID.randomUUID());sql("UPDATE fee_rates SET don_gia=21.21 WHERE ma_loai_thu='SVC_A' AND ngay_ap_dung='2026-12-14'");
            assertEquals(Outcome.STALE_PREVIEW,s.export(r).outcome());neither(r.requestId());
            assertEquals(Outcome.STALE_PREVIEW,s.export(r).outcome());
            var p=request(s,UUID.randomUUID());var random=new Request(p.requestId(),UUID.randomUUID(),p.codes(),p.metadata());assertEquals(Outcome.STALE_PREVIEW,s.export(random).outcome());neither(p.requestId());
            var m=request(s,UUID.randomUUID());var missing=new Request(m.requestId(),m.previewToken(),List.of("MISSING"),m.metadata());assertEquals(Outcome.NOT_FOUND,s.export(missing).outcome());neither(m.requestId());
        }
    }
    @Test void failedOrUnresolvedRequestIdsCannotBeAdoptedByFreshRetry() throws Exception {
        for(boolean unresolved:new boolean[]{false,true}){
            UUID id=UUID.randomUUID();try(var s=create(p->{if(p==(unresolved?Point.AFTER_STARTED:Point.AFTER_ARTIFACT))throw new IOException("TEST failure");})){
                assertEquals(Outcome.SYSTEM_ERROR,s.export(request(s,id)).outcome());neither(id);
            }
            try(var retry=create(p->{})){
                assertEquals(unresolved?Outcome.SYSTEM_ERROR:Outcome.VALIDATION_ERROR,retry.export(request(retry,id)).outcome());neither(id);
                assertEquals(unresolved?Outcome.SYSTEM_ERROR:Outcome.NOT_FOUND,retry.resolve(id).outcome());
            }
        }
    }
}
