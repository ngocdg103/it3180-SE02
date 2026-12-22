package com.bluemoon.export.backend;

import com.bluemoon.export.*;
import com.bluemoon.export.ExportContract.*;
import static com.bluemoon.export.ExportContract.Outcome.*;
import com.bluemoon.export.client.ExportClient;
import com.bluemoon.dao.*;
import com.bluemoon.models.*;
import com.bluemoon.models.FeeCatalog.*;
import java.io.*;
import java.nio.file.*;
import java.net.*;
import java.net.http.*;
import java.security.*;
import javax.net.ssl.*;
import java.sql.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

/** Actual production classes, real scoped grants, fresh dedicated TEST source/store per invocation. */
@EnabledIfEnvironmentVariable(named="ME_MYSQL_TEST",matches="1")
class ManagedExportMySqlIT {
    static ExportDatabase runtime,worker,accounts,authStore,source,desktop;
    static final Filter FILTER=new Filter(LocalDate.of(2026,12,14),null,FeeStatus.DANG_AP_DUNG);
    static final byte[] KEY=Base64.getDecoder().decode(System.getenv().getOrDefault("ME_FINGERPRINT_KEY",Base64.getEncoder().encodeToString(new byte[32])));
    com.bluemoon.services.TrustedAuthBackendService coreAuth;
    BackendLease lease;ExportAuth auth;ManagedStore store;CatalogExportService service;String token;
    @TempDir Path temp;
    static Connection admin(boolean managed)throws SQLException {
        var c=DriverManager.getConnection(System.getenv("ME_ADMIN_URL"),System.getenv("ME_ADMIN_USER"),System.getenv("ME_ADMIN_PASSWORD"));
        String schema=System.getenv(managed?"ME_TEST_STORE":"ME_TEST_SOURCE");if(!schema.matches("mep_(src|store)_[a-z0-9]+_test"))throw new SQLException("Fresh owned TEST schema required");c.setCatalog(schema);return c;
    }
    static void sql(boolean managed,String sql,Object... args)throws Exception {try(var c=admin(managed);var q=c.prepareStatement(sql)){for(int i=0;i<args.length;i++)q.setObject(i+1,args[i]);q.execute();}}
    static long number(String sql,Object... args)throws Exception {try(var c=admin(true);var q=c.prepareStatement(sql)){for(int i=0;i<args.length;i++)q.setObject(i+1,args[i]);try(var r=q.executeQuery()){r.next();return r.getLong(1);}}}
    @BeforeAll static void schema()throws Exception {
        runtime=ExportDatabase.environment("ME_RUNTIME");worker=ExportDatabase.environment("ME_WORKER");accounts=ExportDatabase.environment("ME_ACCOUNTS");authStore=ExportDatabase.environment("ME_AUTH_STORE");source=ExportDatabase.environment("ME_SOURCE");desktop=ExportDatabase.environment("ME_DESKTOP");
        try(var c=admin(false);var q=c.createStatement();var r=q.executeQuery("SELECT VERSION()")){r.next();assertTrue(r.getString(1).startsWith("8."));}
        String hash=org.mindrot.jbcrypt.BCrypt.hashpw("fixture-pass",org.mindrot.jbcrypt.BCrypt.gensalt(4));
        for(int i=100;i<180;i++)sql(false,"INSERT INTO users(id,username,password_hash,ho_ten,role) VALUES(?,?,?,'SYNTHETIC','ADMIN')",i,"actor"+i,hash);
    }
    @BeforeEach void setup()throws Exception {
        // Only this invocation's new fixture schemas: retain audit and ledger; discard synthetic payloads between scenarios.
        sql(true,"UPDATE requests SET state=IF(state='COMMITTED','EXPIRED','FAILED') WHERE state IN ('COMMITTED','INTENT','RESERVED')");sql(true,"DELETE FROM chunks");sql(true,"DELETE FROM download_leases");sql(true,"DELETE FROM previews");sql(true,"UPDATE sessions SET active=0");
        sql(false,"UPDATE users SET role='ADMIN',trang_thai='ACTIVE',so_lan_sai=0,locked_until=NULL");sql(false,"DELETE FROM fee_rates");sql(false,"DELETE FROM fee_types");
        sql(false,"INSERT INTO fee_types VALUES('A',?,'BAT_BUOC','THEO_CAN_HO',9999.99,'DANG_AP_DUNG'),('M','Missing','BAT_BUOC','THEO_CAN_HO',9999.99,'DANG_AP_DUNG'),('V','Voluntary','DONG_GOP','TU_NGUYEN',0,'DANG_AP_DUNG')"," \t\u00a0\ufeff=SUM(1,2)\r\n\"PhÃ­ ðŸ˜€\"");
        sql(false,"INSERT INTO fee_rates(ma_loai_thu,don_gia,ngay_ap_dung) VALUES('A',10.10,'2026-01-01'),('A',20.20,'2026-12-14'),('A',30.30,'2027-01-01')");boot();
    }
    void boot()throws Exception {
        lease=new BackendLease(runtime::open);
        boolean linked="1".equals(System.getenv("ME_LINKED_CORE_TEST"));
        var core=linked?ExportDatabase.environment("ME_CORE"):null;
        auth=linked?new ExportAuth(accounts::open,authStore::open,core::open,lease.epoch):new ExportAuth(accounts::open,authStore::open,lease.epoch);
        coreAuth=linked?new com.bluemoon.services.TrustedAuthBackendService(new com.bluemoon.dao.MySqlTrustedAuthRepository(core::open),new ManagedExportScopeBridge(auth),lease.epoch):null;
        store=new ManagedStore(runtime::open,worker::open,auth,lease.epoch);service=new CatalogExportService(store,new FeeCatalogDAO(source::open),KEY);token=login("actor100","fixture-pass").token();
    }
    /** Same ME assertions, optionally driven through the final combined production Auth boundary. */
    ExportAuth.Login login(String username,String password)throws Exception {
        if(coreAuth==null)return auth.login(username,password);
        var core=coreAuth.login(username,password);if(!core.authResult().isSuccess())throw new Rejected(DENIED);
        var minted=coreAuth.mintExportSession(core.bearerToken());
        if(!minted.authorized()){coreAuth.logout(core.bearerToken());throw new Rejected(DENIED);}
        return new ExportAuth.Login(minted.exportBearerToken(),minted.account());
    }
    @AfterEach void close()throws Exception {if(lease!=null)lease.close();}
    CatalogExportService faults(ManagedStore.Faults f){return new CatalogExportService(new ManagedStore(runtime::open,worker::open,auth,lease.epoch,f),new FeeCatalogDAO(source::open),KEY);}
    Map<String,String> request(CatalogExportService svc,String t)throws Exception {
        var p=svc.preview(t,FILTER);var fields=new HashMap<String,String>(Map.of("id",UUID.randomUUID().toString(),"preview",p.data().get("preview"),"codes","A,M,V","recipient","PRIVATE_RECIPIENT","purpose","PRIVATE_PURPOSE"));fields.put("fingerprint",CatalogExportService.requestFingerprint(fields));return fields;
    }
    void noBytesOrSuccess(String id)throws Exception {assertEquals(0,number("SELECT COUNT(*) FROM chunks WHERE request_id=?",id));assertEquals(0,number("SELECT COUNT(*) FROM audit_logs WHERE request_id=? AND action='FEE_CATALOG_EXPORT' AND outcome='SUCCESS'",id));assertThrows(Exception.class,()->store.beginDownload(token,id));}
    static SSLContext clientTls()throws Exception {
        var ks=KeyStore.getInstance("PKCS12");try(var in=Files.newInputStream(Path.of(System.getenv("ME_TLS_KEYSTORE")))){ks.load(in,System.getenv("ME_TLS_PASSWORD").toCharArray());}
        var trust=TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());trust.init(ks);var ssl=SSLContext.getInstance("TLS");ssl.init(null,trust.getTrustManagers(),null);return ssl;
    }
    static Path java(){return Path.of(System.getProperty("java.home"),"bin",System.getProperty("os.name").startsWith("Windows")?"java.exe":"java");}
    static final Map<Process,Thread> collectors=new ConcurrentHashMap<>();
    static void stop(Process child)throws Exception {child.destroy();if(!child.waitFor(10,TimeUnit.SECONDS)){child.destroyForcibly();assertTrue(child.waitFor(10,TimeUnit.SECONDS));}child.getInputStream().close();var reader=collectors.remove(child);if(reader!=null){reader.join(5000);assertFalse(reader.isAlive(),"Backend log collector did not stop");}assertFalse(child.isAlive());}
    Process server(int port,Path log)throws Exception {var p=new ProcessBuilder(java().toString(),"-cp",System.getProperty("java.class.path"),ExportServerMain.class.getName());p.environment().put("ME_PORT",Integer.toString(port));p.redirectErrorStream(true);var child=p.start();var reader=new Thread(()->{try(var lines=new BufferedReader(new InputStreamReader(child.getInputStream(),java.nio.charset.StandardCharsets.UTF_8))){String line;while((line=lines.readLine())!=null)Files.writeString(log,line+"\n",StandardOpenOption.CREATE,StandardOpenOption.APPEND);}catch(IOException closed){}},"test-backend-log");reader.setDaemon(true);collectors.put(child,reader);reader.start();long end=System.nanoTime()+TimeUnit.SECONDS.toNanos(20);while(System.nanoTime()<end){if(Files.exists(log)&&Files.readString(log).contains("MANAGED_EXPORT_READY"))return child;if(!child.isAlive())fail(Files.readString(log));Thread.sleep(50);}stop(child);throw new AssertionError("Backend startup timeout");}
    @Test void me01_realSeparateHttpsBackendClientCreatesDownloadsAndRestartDeniesOldSession()throws Exception {
        lease.close();lease=null;int port;try(var socket=new java.net.ServerSocket(0)){port=socket.getLocalPort();}Path log=temp.resolve("server.txt");Process child=server(port,log);
        try(var client=new ExportClient(URI.create("https://localhost:"+port),clientTls(),temp.resolve("journal"))){
            var actor=client.login("actor100","fixture-pass");assertEquals(Role.ADMIN,actor.role());var p=client.preview(FILTER);assertEquals(3,p.snapshot().rows().size());var pending=client.pending(p.token(),List.of("A","M","V"),new Metadata("PRIVATE_RECIPIENT","PRIVATE_PURPOSE"));var r=client.create(pending,p.token(),List.of("A","M","V"),new Metadata("PRIVATE_RECIPIENT","PRIVATE_PURPOSE"));assertEquals(SUCCESS,r.outcome());
            assertEquals("COMMITTED",r.data().get("state"));Path target=temp.resolve("chosen.csv");client.download(pending.id(),target);String csv=Files.readString(target);assertTrue(csv.startsWith(ExportCsv.HEADER));assertTrue(csv.contains("20.20"));assertFalse(csv.contains("9999.99"));assertTrue(csv.contains("CHUA_CO_GIA"));assertTrue(csv.contains("KHONG_AP_DUNG"));assertTrue(csv.contains("\"' \t"));assertFalse(csv.contains("PRIVATE_"));assertEquals(1,number("SELECT COUNT(*) FROM audit_logs WHERE request_id=? AND action='FEE_CATALOG_EXPORT' AND outcome='SUCCESS'",pending.id()));
            stop(child);child=server(port,temp.resolve("restart.txt"));assertThrows(Exception.class,()->client.download(pending.id(),temp.resolve("old.csv")));
            client.login("actor100","fixture-pass");assertEquals(SUCCESS,client.resolve(pending).outcome());assertThrows(Exception.class,()->client.download(pending.id(),temp.resolve("new-login.csv")));assertFalse(Files.exists(temp.resolve("old.csv")));assertFalse(Files.exists(temp.resolve("new-login.csv")));
            assertFalse(Files.readString(log).contains("PRIVATE_"));
        }finally{stop(child);}
    }
    static <T> T fx(Callable<T> action)throws Exception {
        var ready=new CompletableFuture<Void>();try{javafx.application.Platform.startup(()->{javafx.application.Platform.setImplicitExit(false);ready.complete(null);});}catch(IllegalStateException started){ready.complete(null);}ready.get(10,TimeUnit.SECONDS);
        var result=new CompletableFuture<T>();javafx.application.Platform.runLater(()->{try{result.complete(action.call());}catch(Throwable failure){result.completeExceptionally(failure);}});return result.get(15,TimeUnit.SECONDS);
    }
    static void idle(com.bluemoon.controllers.FeeCatalogController ui)throws Exception {
        long end=System.nanoTime()+TimeUnit.SECONDS.toNanos(20);while(System.nanoTime()<end){if(fx(()->!ui.busyProperty().get()))return;Thread.sleep(20);}fail("UI did not settle");
    }
    @Test void me01b_realJavaFxViewUsesHttpsOffFxCreatesDownloadsDeletesAndCloses()throws Exception {
        lease.close();lease=null;int port;try(var socket=new java.net.ServerSocket(0)){port=socket.getLocalPort();}Process child=server(port,temp.resolve("ui-server.txt"));
        try(var client=new ExportClient(URI.create("https://localhost:"+port),clientTls(),temp.resolve("ui-journal"))){
            var adapter=new com.bluemoon.services.ManagedAuthenticationService(client);assertEquals(com.bluemoon.services.AuthStatus.SUCCESS,adapter.login("actor100","fixture-pass").status());
            var ui=fx(()->new com.bluemoon.controllers.FeeCatalogController(client,Clock.fixed(FILTER.date().atStartOfDay(ZoneOffset.UTC).toInstant(),ZoneOffset.UTC),text->true,window->temp.resolve("ui-chosen.csv")));
            var scene=fx(()->new javafx.scene.Scene(ui.view()));idle(ui);
            fx(()->{((javafx.scene.control.Button)scene.lookup("#catalogPreview")).fire();return null;});idle(ui);
            fx(()->{var table=(javafx.scene.control.TableView<?>)scene.lookup("#catalogTable");assertEquals(3,table.getItems().size());table.getSelectionModel().selectAll();((javafx.scene.control.TextField)scene.lookup("#catalogRecipient")).setText("QA recipient");((javafx.scene.control.TextField)scene.lookup("#catalogPurpose")).setText("QA purpose");((javafx.scene.control.Button)scene.lookup("#catalogExport")).fire();return null;});idle(ui);
            assertEquals(1,number("SELECT COUNT(*) FROM requests WHERE state='COMMITTED'"));
            String uiId;try(var c=admin(true);var q=c.createStatement();var r=q.executeQuery("SELECT id FROM requests WHERE state='COMMITTED'")){assertTrue(r.next());uiId=r.getString(1);}
            fx(()->{assertFalse(((javafx.scene.control.Button)scene.lookup("#catalogDownload")).isDisabled());((javafx.scene.control.Button)scene.lookup("#catalogDownload")).fire();return null;});idle(ui);assertTrue(Files.readString(temp.resolve("ui-chosen.csv")).startsWith(ExportCsv.HEADER));
            fx(()->{((javafx.scene.control.Button)scene.lookup("#catalogDelete")).fire();return null;});idle(ui);assertEquals(0,number("SELECT COUNT(*) FROM chunks"));assertEquals(1,number("SELECT COUNT(*) FROM audit_logs WHERE action='FEE_CATALOG_EXPORT' AND outcome='SUCCESS' AND request_id=?",uiId));
            assertTrue(adapter.login("actor100","fixture-pass").isSuccess());fx(()->{assertTrue(ui.view().isDisabled());return null;});assertEquals(SUCCESS,client.ownRequests().outcome());
            var nextPreview=client.preview(FILTER);fx(()->{ui.close();return null;});var nextPending=client.pending(nextPreview.token(),List.of("A"),new Metadata("Relogin recipient","Relogin purpose"));assertEquals(SUCCESS,client.create(nextPending,nextPreview.token(),List.of("A"),new Metadata("Relogin recipient","Relogin purpose")).outcome());adapter.logout();assertEquals(DENIED,client.ownRequests().outcome());
        }finally{com.bluemoon.services.FeeCategorySessionFixture.use(null);stop(child);}
    }
    @Test void me02_oldFourNegativeRequirementsReplacedByProductionRollbackGuards()throws Exception {
        for(String trigger:List.of("chunks","started","success")){
            String ddl=switch(trigger){case "chunks"->"CREATE TRIGGER reject_payload BEFORE INSERT ON chunks FOR EACH ROW SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='TEST payload rejected'";case "started"->"CREATE TRIGGER reject_payload BEFORE INSERT ON audit_logs FOR EACH ROW BEGIN IF NEW.outcome='STARTED' THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='TEST audit rejected'; END IF; END";default->"CREATE TRIGGER reject_payload BEFORE INSERT ON audit_logs FOR EACH ROW BEGIN IF NEW.action='FEE_CATALOG_EXPORT' AND NEW.outcome='SUCCESS' THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='TEST audit rejected'; END IF; END";};
            var req=request(service,token);sql(true,ddl);try{assertThrows(Exception.class,()->service.create(token,req));noBytesOrSuccess(req.get("id"));}finally{sql(true,"DROP TRIGGER reject_payload");}
        }
        var svc=faults(p->{if(p==ManagedStore.Point.BEFORE_COMMIT)sql(false,"UPDATE users SET role='RESIDENT' WHERE id=100");});var req=request(svc,token);assertThrows(Exception.class,()->svc.create(token,req));noBytesOrSuccess(req.get("id"));
    }
    @Test void me03_lostCommitReplyRetrySameUuidAndDifferentFingerprint()throws Exception {
        var svc=faults(p->{if(p==ManagedStore.Point.AFTER_COMMIT)throw new IOException("TEST lost response");});var req=request(svc,token);assertEquals(UNKNOWN,assertThrows(Rejected.class,()->svc.create(token,req)).outcome);
        assertEquals("COMMITTED",service.resolve(token,req.get("id"),req.get("fingerprint")).data().get("state"));assertEquals(SUCCESS,service.create(token,req).outcome());
        var changed=new HashMap<>(req);changed.put("purpose","changed");changed.put("fingerprint",CatalogExportService.requestFingerprint(changed));assertEquals(CONFLICT,assertThrows(Rejected.class,()->service.create(token,changed)).outcome);assertEquals(1,number("SELECT COUNT(*) FROM audit_logs WHERE request_id=? AND action='FEE_CATALOG_EXPORT' AND outcome='SUCCESS'",req.get("id")));
    }
    @Test void me04_realChildCrashesAtFiveTransactionBoundariesAndRestartResolve()throws Exception {
        for(var point:List.of(ManagedStore.Point.AFTER_INTENT,ManagedStore.Point.AFTER_BEGIN,ManagedStore.Point.AFTER_ARTIFACT,ManagedStore.Point.AFTER_SUCCESS,ManagedStore.Point.BEFORE_COMMIT,ManagedStore.Point.AFTER_COMMIT)){
            lease.close();lease=null;String id=UUID.randomUUID().toString();Path log=temp.resolve(point+".txt");var child=new ProcessBuilder(java().toString(),"-cp",System.getProperty("java.class.path"),ManagedExportCrashChild.class.getName(),id,point.name()).redirectErrorStream(true).redirectOutput(log.toFile()).start();assertTrue(child.waitFor(30,TimeUnit.SECONDS));assertEquals(44,child.exitValue(),Files.readString(log));boot();
            var result=service.resolve(token,id,"");assertEquals(point==ManagedStore.Point.AFTER_COMMIT?"COMMITTED":"FAILED",result.data().get("state"));
            assertEquals(point==ManagedStore.Point.AFTER_COMMIT?1:0,number("SELECT COUNT(*) FROM audit_logs WHERE request_id=? AND action='FEE_CATALOG_EXPORT' AND outcome='SUCCESS'",id));assertThrows(Exception.class,()->store.beginDownload(token,id));
        }
    }
    @Test void me03b_actualHttpsResponseLostAfterCommitResolvesWithoutSecondSuccess()throws Exception {
        var committed=new CountDownLatch(1);var release=new CountDownLatch(1);
        var svc=faults(p->{if(p==ManagedStore.Point.AFTER_COMMIT){committed.countDown();assertTrue(release.await(10,TimeUnit.SECONDS));}});
        var req=request(svc,token);
        try(var server=new ExportHttpServer(new InetSocketAddress("127.0.0.1",0),ExportServerMain.tls(Path.of(System.getenv("ME_TLS_KEYSTORE")),System.getenv("ME_TLS_PASSWORD").toCharArray()),lease,auth,svc,coreAuth)){
            server.start();var http=HttpClient.newBuilder().sslContext(clientTls()).build();
            var request=HttpRequest.newBuilder(URI.create("https://localhost:"+server.port()+"/exports")).header("Authorization","Bearer "+token).POST(HttpRequest.BodyPublishers.ofByteArray(ExportWire.encode(req))).build();
            var reply=http.sendAsync(request,HttpResponse.BodyHandlers.ofByteArray());assertTrue(committed.await(10,TimeUnit.SECONDS));assertTrue(reply.cancel(true));release.countDown();
            Reply resolved=null;for(int i=0;i<40;i++){try{resolved=service.resolve(token,req.get("id"),req.get("fingerprint"));break;}catch(Rejected e){assertEquals(UNKNOWN,e.outcome);Thread.sleep(50);}}
            assertNotNull(resolved);assertEquals("COMMITTED",resolved.data().get("state"));assertEquals(SUCCESS,service.create(token,req).outcome());assertEquals(1,number("SELECT COUNT(*) FROM audit_logs WHERE request_id=? AND action='FEE_CATALOG_EXPORT' AND outcome='SUCCESS'",req.get("id")));
        }finally{release.countDown();}
    }
    @Test void me05_noSessionResidentForeignOwnerAndForgedClaimsDeniedBeforeSource()throws Exception {
        var access=new AtomicInteger();FeeCatalogRepository repo=new FeeCatalogRepository(){public Snapshot preview(Filter f){access.incrementAndGet();throw new AssertionError();}public List<Row> selectedIfUnchanged(Snapshot s,Collection<String> c){throw new AssertionError();}};
        var deny=new CatalogExportService(store,repo,KEY);assertThrows(Rejected.class,()->deny.preview("forged",FILTER));assertEquals(0,access.get());sql(false,"UPDATE users SET role='RESIDENT' WHERE id=101");assertEquals(DENIED,assertThrows(Rejected.class,()->login("actor101","fixture-pass")).outcome);
        var req=request(service,token);service.create(token,req);String foreign=login("actor102","fixture-pass").token();assertThrows(Rejected.class,()->store.beginDownload(foreign,req.get("id")));
        var forged=new HashMap<>(request(service,token));forged.put("actor","102");assertEquals(VALIDATION_ERROR,assertThrows(Rejected.class,()->service.create(token,forged)).outcome);
    }
    String component(String actor,int size,ManagedStore target)throws Exception {
        String t=login(actor,"fixture-pass").token();try(var c=target.open()){
            String id=UUID.randomUUID().toString();assertTrue(ManagedStore.requestLock(c,id));target.admit(c,t,id,"0".repeat(64));
            var md=ExportCsv.sha();byte[] chunk=new byte[65536];Arrays.fill(chunk,(byte)'x');for(int left=size;left>0;left-=Math.min(left,chunk.length))md.update(chunk,0,Math.min(left,chunk.length));
            target.reserve(c,t,id,new ExportCsv.Count(size,HexFormat.of().formatHex(md.digest())),1000);
            target.commit(c,t,id,out->{for(int left=size;left>0;left-=Math.min(left,chunk.length))out.write(chunk,0,Math.min(left,chunk.length));},()->{});return id;
        }
    }
    @Test void me06_revokeBeforeAndBetweenChunksAndLogoutRelogin()throws Exception {
        String id=component("actor100",4*1024*1024,store);token=login("actor100","fixture-pass").token(); // new login deliberately cannot adopt component artifact
        assertThrows(Rejected.class,()->store.beginDownload(token,id));
        // Same-session component writer for streaming revocation test.
        String t=login("actor103","fixture-pass").token();String rid=rawWithToken(t,4*1024*1024,store);
        var chunks=new AtomicInteger();var revoked=new ManagedStore(runtime::open,worker::open,auth,lease.epoch,p->{if(p==ManagedStore.Point.BEFORE_CHUNK&&chunks.incrementAndGet()==2)sql(false,"UPDATE users SET role='RESIDENT' WHERE id=103");});
        var transfer=revoked.beginDownload(t,rid);var bytes=new AtomicLong();var out=new OutputStream(){public void write(int b){bytes.incrementAndGet();}public void write(byte[] b,int off,int n){assertTrue(n<=65536);bytes.addAndGet(n);}};
        assertThrows(Rejected.class,()->revoked.stream(t,transfer,out));assertEquals(65536,bytes.get());revoked.finishDownload(transfer,false);assertEquals(0,number("SELECT COUNT(*) FROM audit_logs WHERE request_id=? AND phase='DOWNLOAD_RESPONSE_COMPLETED'",rid));
        auth.logout(token);assertThrows(Rejected.class,()->store.beginDownload(token,id));
    }
    String rawWithToken(String t,int size,ManagedStore target)throws Exception {
        try(var c=target.open()){String id=UUID.randomUUID().toString();assertTrue(ManagedStore.requestLock(c,id));target.admit(c,t,id,"0".repeat(64));byte[] chunk=new byte[65536];var md=ExportCsv.sha();for(int left=size;left>0;left-=Math.min(left,chunk.length))md.update(chunk,0,Math.min(left,chunk.length));target.reserve(c,t,id,new ExportCsv.Count(size,HexFormat.of().formatHex(md.digest())),1000);target.commit(c,t,id,out->{for(int left=size;left>0;left-=Math.min(left,chunk.length))out.write(chunk,0,Math.min(left,chunk.length));},()->{});return id;}
    }
    @Test void me07_exactByteRowUserGlobalLimitsAndPlusOne()throws Exception {
        try(var c=store.open()){String id=UUID.randomUUID().toString();ManagedStore.requestLock(c,id);store.admit(c,token,id,"0".repeat(64));assertEquals(CAPACITY,assertThrows(Rejected.class,()->store.reserve(c,token,id,new ExportCsv.Count(4194305,"0".repeat(64)),1000)).outcome);store.fail(c,id);}
        // Component byte/store boundaries are separate from business row field-length limits.
        for(int actor=100;actor<116;actor++){String t=login("actor"+actor,"fixture-pass").token();for(int i=0;i<4;i++)rawWithToken(t,4194304,store);try(var c=store.open()){String id=UUID.randomUUID().toString();ManagedStore.requestLock(c,id);store.admit(c,t,id,"0".repeat(64));assertEquals(CAPACITY,assertThrows(Rejected.class,()->store.reserve(c,t,id,new ExportCsv.Count(1,"0".repeat(64)),1)).outcome);store.fail(c,id);}}
        assertEquals(268435456,number("SELECT SUM(byte_count) FROM requests WHERE state='COMMITTED'"));assertEquals(65536,number("SELECT MAX(OCTET_LENGTH(payload)) FROM chunks"));
        // A fresh actor is below its own quota: this rejection isolates the GLOBAL limit.
        String fresh=login("actor116","fixture-pass").token();try(var c=store.open()){String id=UUID.randomUUID().toString();ManagedStore.requestLock(c,id);store.admit(c,fresh,id,"0".repeat(64));assertEquals(CAPACITY,assertThrows(Rejected.class,()->store.reserve(c,fresh,id,new ExportCsv.Count(1,"0".repeat(64)),1)).outcome);store.fail(c,id);}
        var removed=new ArrayList<String>();try(var c=admin(true);var q=c.createStatement();var r=q.executeQuery("SELECT id FROM requests WHERE state='COMMITTED' ORDER BY id LIMIT 2")){while(r.next())removed.add(r.getString(1));}
        String administrator=login("actor100","fixture-pass").token();for(String id:removed)store.delete(administrator,id,true);assertEquals(260046848,number("SELECT SUM(byte_count) FROM requests WHERE state='COMMITTED'"));
        var gate=new CyclicBarrier(8);var racePool=Executors.newFixedThreadPool(8);int accepted=0;
        try{var jobs=new ArrayList<Future<Boolean>>();for(int actor=160;actor<168;actor++){String name="actor"+actor;jobs.add(racePool.submit(()->{gate.await();try{component(name,4194304,store);return true;}catch(Rejected full){assertEquals(CAPACITY,full.outcome);return false;}}));}for(var job:jobs)if(job.get(60,TimeUnit.SECONDS))accepted++;}finally{racePool.shutdownNow();}
        assertEquals(2,accepted);assertEquals(268435456,number("SELECT SUM(byte_count) FROM requests WHERE state='COMMITTED'"));store.reconcileAbandoned();assertEquals(0,number("SELECT COUNT(*) FROM requests WHERE state IN ('INTENT','RESERVED')"));
        sql(true,"UPDATE requests SET state='EXPIRED' WHERE state='COMMITTED'");sql(true,"DELETE FROM chunks");
        sql(false,"DELETE FROM fee_rates");sql(false,"DELETE FROM fee_types");try(var c=admin(false);var q=c.prepareStatement("INSERT INTO fee_types VALUES(?,?,'DONG_GOP','TU_NGUYEN',0,'DANG_AP_DUNG')")){for(int i=0;i<1000;i++){q.setString(1,String.format("X%04d",i));q.setString(2,"Synthetic");q.addBatch();}q.executeBatch();}
        token=login("actor100","fixture-pass").token();assertEquals(SUCCESS,service.preview(token,FILTER).outcome());sql(false,"INSERT INTO fee_types VALUES('X1000','Synthetic','DONG_GOP','TU_NGUYEN',0,'DANG_AP_DUNG')");assertEquals(CAPACITY,assertThrows(Rejected.class,()->service.preview(token,FILTER)).outcome);
    }
    @Test void me08_atomicSameActorAndGlobalRacesAndEightReal4MiBCommits()throws Exception {
        assertEquals(1,race(Collections.nCopies(12,token)));
        sql(true,"UPDATE requests SET state='FAILED' WHERE state='INTENT'");var tokens=new ArrayList<String>();for(int i=120;i<136;i++)tokens.add(login("actor"+i,"fixture-pass").token());assertEquals(8,race(tokens));assertEquals(8,number("SELECT COUNT(*) FROM requests WHERE state='INTENT'"));
        sql(true,"UPDATE requests SET state='FAILED' WHERE state='INTENT'");var barrier=new CyclicBarrier(8);var pool=Executors.newFixedThreadPool(8);
        try{var jobs=new ArrayList<Future<String>>();for(int i=140;i<148;i++){String actor="actor"+i;jobs.add(pool.submit(()->{barrier.await();return component(actor,4194304,store);}));}for(var job:jobs)assertNotNull(job.get(60,TimeUnit.SECONDS));}finally{pool.shutdownNow();}
        assertEquals(8,number("SELECT COUNT(*) FROM requests WHERE state='COMMITTED'"));assertEquals(33554432,number("SELECT SUM(OCTET_LENGTH(payload)) FROM chunks"));
        System.out.println("EIGHT_CREATE_HEAP_USED_BYTES="+java.lang.management.ManagementFactory.getMemoryMXBean().getHeapMemoryUsage().getUsed());
    }
    int race(List<String> tokens)throws Exception {var pool=Executors.newFixedThreadPool(tokens.size());var barrier=new CyclicBarrier(tokens.size());try{var jobs=new ArrayList<Future<Boolean>>();for(String t:tokens)jobs.add(pool.submit(()->{barrier.await();try(var c=store.open()){String id=UUID.randomUUID().toString();ManagedStore.requestLock(c,id);try{store.admit(c,t,id,"0".repeat(64));return true;}catch(Rejected e){assertEquals(BUSY,e.outcome);return false;}}}));int admitted=0;for(var job:jobs)if(job.get(30,TimeUnit.SECONDS))admitted++;return admitted;}finally{pool.shutdownNow();}}
    @Test void me09_expiryIndependentOfCleanupRetryAuditAndLedgerRetained()throws Exception {
        var req=request(service,token);service.create(token,req);String id=req.get("id");sql(true,"UPDATE requests SET expires=UTC_TIMESTAMP(6) WHERE id=?",id);assertThrows(Rejected.class,()->store.beginDownload(token,id));
        sql(true,"CREATE TRIGGER reject_delete BEFORE INSERT ON audit_logs FOR EACH ROW BEGIN IF NEW.action='FEE_CATALOG_DELETE' THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='TEST delete audit'; END IF; END");
        try{assertThrows(SQLException.class,()->store.cleanup());assertTrue(number("SELECT COUNT(*) FROM chunks WHERE request_id=?",id)>0);}finally{sql(true,"DROP TRIGGER reject_delete");}
        store.cleanup();store.cleanup();assertEquals(0,number("SELECT COUNT(*) FROM chunks WHERE request_id=?",id));assertEquals(1,number("SELECT COUNT(*) FROM requests WHERE id=? AND state='EXPIRED'",id));assertEquals(1,number("SELECT COUNT(*) FROM audit_logs WHERE request_id=? AND action='FEE_CATALOG_EXPORT' AND outcome='SUCCESS'",id));
    }
    @Test void me10_ownerDeleteForeignDenyAdminMetadataRevokeAtomicAudit()throws Exception {
        var req=request(service,token);service.create(token,req);String id=req.get("id");sql(false,"UPDATE users SET role='ACCOUNTANT' WHERE id=101");String accountant=login("actor101","fixture-pass").token();assertThrows(Rejected.class,()->store.delete(accountant,id,true));
        sql(true,"CREATE TRIGGER reject_delete BEFORE INSERT ON audit_logs FOR EACH ROW BEGIN IF NEW.action='FEE_CATALOG_DELETE' THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='TEST delete audit'; END IF; END");try{assertThrows(SQLException.class,()->store.delete(token,id,true));assertNotNull(store.beginDownload(token,id));}finally{sql(true,"DROP TRIGGER reject_delete");}
        String admin=login("actor102","fixture-pass").token();assertThrows(Rejected.class,()->store.beginDownload(admin,id));store.delete(admin,id,true);assertThrows(Rejected.class,()->store.beginDownload(token,id));assertEquals(1,number("SELECT COUNT(*) FROM requests WHERE id=? AND state='DELETED'",id));
    }
    @Test void me11_downloadStartAuditFailureAndDisconnectDoNotProduceDeliverySuccess()throws Exception {
        var req=request(service,token);service.create(token,req);String id=req.get("id");sql(true,"CREATE TRIGGER reject_download BEFORE INSERT ON audit_logs FOR EACH ROW BEGIN IF NEW.phase='DOWNLOAD_STARTED' THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='TEST start audit'; END IF; END");try{assertThrows(SQLException.class,()->store.beginDownload(token,id));}finally{sql(true,"DROP TRIGGER reject_download");}
        var transfer=store.beginDownload(token,id);assertThrows(IOException.class,()->store.stream(token,transfer,new OutputStream(){public void write(int b)throws IOException{throw new IOException("TEST disconnect");}public void write(byte[] b,int o,int n)throws IOException{throw new IOException("TEST disconnect");}}));store.finishDownload(transfer,false);assertFalse(store.deliveryCompleted(token,id,transfer.lease()));assertEquals(1,number("SELECT COUNT(*) FROM audit_logs WHERE request_id=? AND action='FEE_CATALOG_EXPORT' AND outcome='SUCCESS'",id));
    }
    @Test void me12_scopedDesktopAllDmlAndAuditMutationDeniedDigestTamperFailsClosed()throws Exception {
        try(var c=desktop.open();var q=c.createStatement()){
            String db=System.getenv("ME_TEST_STORE");for(String table:List.of("requests","chunks","audit_logs","sessions","previews"))for(String statement:List.of("SELECT * FROM "+db+"."+table,"INSERT INTO "+db+"."+table+" VALUES()","UPDATE "+db+"."+table+" SET "+(table.equals("chunks")?"sequence_no=0":table.equals("audit_logs")?"actor=0":table.equals("requests")?"actor=0":table.equals("sessions")?"actor=0":"kind='ALL'"),"DELETE FROM "+db+"."+table)){
                var error=assertThrows(SQLException.class,()->q.execute(statement));assertTrue(Set.of(1142,1143).contains(error.getErrorCode()),error.getMessage());
            }
        }
        var req=request(service,token);service.create(token,req);String id=req.get("id");try(var c=runtime.open();var q=c.createStatement()){assertThrows(SQLException.class,()->q.execute("UPDATE audit_logs SET phase='FAKE'"));assertThrows(SQLException.class,()->q.execute("DELETE FROM audit_logs"));}
        sql(true,"UPDATE chunks SET payload='tampered' WHERE request_id=? AND sequence_no=0",id);assertThrows(Rejected.class,()->store.beginDownload(token,id));assertEquals(UNKNOWN,assertThrows(Rejected.class,()->service.resolve(token,id,req.get("fingerprint"))).outcome);
    }
    @Test void me13_stalePreviewMissingSelectionAndSourceBusinessUnchanged()throws Exception {
        var req=request(service,token);sql(false,"UPDATE fee_rates SET don_gia=21.21 WHERE ma_loai_thu='A' AND ngay_ap_dung='2026-12-14'");assertEquals(STALE_PREVIEW,assertThrows(Rejected.class,()->service.create(token,req)).outcome);noBytesOrSuccess(req.get("id"));
        var missing=new HashMap<>(request(service,token));missing.put("codes","MISSING");missing.put("fingerprint",CatalogExportService.requestFingerprint(missing));assertThrows(SelectionNotFoundException.class,()->service.create(token,missing));noBytesOrSuccess(missing.get("id"));
        var p=service.preview(token,FILTER);service.invalidate(token);var old=new HashMap<>(request(service,token));old.put("preview",p.data().get("preview"));old.put("fingerprint",CatalogExportService.requestFingerprint(old));assertEquals(STALE_PREVIEW,assertThrows(Rejected.class,()->service.create(token,old)).outcome);
        try(var c=admin(false);var q=c.createStatement();var r=q.executeQuery("SELECT COUNT(*),SUM(don_gia) FROM fee_rates")){r.next();assertEquals(3,r.getInt(1));assertEquals(new java.math.BigDecimal("61.61"),r.getBigDecimal(2));}
    }
    @Test void me14_sameUuidConcurrentCallerAndResolveFenceCannotPublishTwice()throws Exception {
        var entered=new CountDownLatch(1);var release=new CountDownLatch(1);var svc=faults(p->{if(p==ManagedStore.Point.AFTER_INTENT){entered.countDown();assertTrue(release.await(10,TimeUnit.SECONDS));}});var req=request(svc,token);var pool=Executors.newSingleThreadExecutor();
        try{var job=pool.submit(()->svc.create(token,req));assertTrue(entered.await(10,TimeUnit.SECONDS));assertEquals(UNKNOWN,assertThrows(Rejected.class,()->service.create(token,req)).outcome);assertEquals(UNKNOWN,assertThrows(Rejected.class,()->service.resolve(token,req.get("id"),req.get("fingerprint"))).outcome);release.countDown();assertEquals(SUCCESS,job.get(20,TimeUnit.SECONDS).outcome());assertEquals(1,number("SELECT COUNT(*) FROM audit_logs WHERE request_id=? AND action='FEE_CATALOG_EXPORT' AND outcome='SUCCESS'",req.get("id")));}finally{release.countDown();pool.shutdownNow();}
        var delayed=request(service,token);assertEquals("FAILED",service.resolve(token,delayed.get("id"),delayed.get("fingerprint")).data().get("state"));assertEquals(CONFLICT,assertThrows(Rejected.class,()->service.create(token,delayed)).outcome);noBytesOrSuccess(delayed.get("id"));
    }
    @Test void me15_exactRemainingQuotaFitsAndConcurrentReservationsDoNotOversubscribe()throws Exception {
        for(int i=0;i<3;i++)rawWithToken(token,4194304,store);rawWithToken(token,4194303,store);rawWithToken(token,1,store);assertEquals(16777216,number("SELECT SUM(byte_count) FROM requests WHERE actor=100 AND state='COMMITTED'"));
        try(var c=store.open()){String id=UUID.randomUUID().toString();ManagedStore.requestLock(c,id);store.admit(c,token,id,"0".repeat(64));assertEquals(CAPACITY,assertThrows(Rejected.class,()->store.reserve(c,token,id,new ExportCsv.Count(1,"0".repeat(64)),1)).outcome);store.fail(c,id);}
    }
    @Test void me16_completionAuditFailureAndPreFirstChunkRevocationFailClosed()throws Exception {
        var req=request(service,token);service.create(token,req);var transfer=store.beginDownload(token,req.get("id"));store.stream(token,transfer,OutputStream.nullOutputStream());
        sql(true,"CREATE TRIGGER reject_completion BEFORE INSERT ON audit_logs FOR EACH ROW BEGIN IF NEW.phase='DOWNLOAD_RESPONSE_COMPLETED' THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='TEST completion rejected'; END IF; END");
        try{assertThrows(Exception.class,()->store.finishDownload(transfer,true));assertFalse(store.deliveryCompleted(token,req.get("id"),transfer.lease()));}finally{sql(true,"DROP TRIGGER reject_completion");}store.finishDownload(transfer,false);
        var noFirst=new ManagedStore(runtime::open,worker::open,auth,lease.epoch,p->{if(p==ManagedStore.Point.BEFORE_CHUNK)sql(false,"UPDATE users SET trang_thai='LOCKED' WHERE id=100");});var next=store.beginDownload(token,req.get("id"));var bytes=new ByteArrayOutputStream();assertThrows(Rejected.class,()->noFirst.stream(token,next,bytes));assertEquals(0,bytes.size());assertEquals(1,number("SELECT COUNT(*) FROM audit_logs WHERE request_id=? AND action='FEE_CATALOG_EXPORT' AND outcome='SUCCESS'",req.get("id")));
    }

    @Test void me17_accountantOwnSessionExportAndRawSnapshotCollisionIsStale()throws Exception {
        sql(false,"UPDATE users SET role='ACCOUNTANT' WHERE id=101");String accountant=login("actor101","fixture-pass").token();var req=request(service,accountant);assertEquals(SUCCESS,service.create(accountant,req).outcome());var download=store.beginDownload(accountant,req.get("id"));store.stream(accountant,download,OutputStream.nullOutputStream());store.finishDownload(download,true);assertTrue(store.deliveryCompleted(accountant,req.get("id"),download.lease()));
        sql(false,"UPDATE fee_types SET ten_loai_thu='=12' WHERE ma_loai_thu='A'");var before=request(service,token);sql(false,"UPDATE fee_types SET ten_loai_thu=? WHERE ma_loai_thu='A'","'=12");assertEquals(STALE_PREVIEW,assertThrows(Rejected.class,()->service.create(token,before)).outcome);noBytesOrSuccess(before.get("id"));
    }

    ExportDatabase.Connections at(java.time.Instant instant){return ()->{var c=runtime.open();try(var q=c.prepareStatement("SET timestamp=?")){q.setBigDecimal(1,java.math.BigDecimal.valueOf(instant.getEpochSecond()).add(java.math.BigDecimal.valueOf(instant.getNano(),9)));q.execute();}return c;};}
    @Test void me18_exactServerTtlMicrosecondBoundaryIndependentOfCleanup()throws Exception {
        var req=request(service,token);service.create(token,req);String id=req.get("id");java.time.Instant expiry;
        try(var c=admin(true);var q=c.prepareStatement("SELECT expires,committed FROM requests WHERE id=?")){q.setString(1,id);try(var r=q.executeQuery()){assertTrue(r.next());var e=r.getObject(1,java.time.LocalDateTime.class);var committed=r.getObject(2,java.time.LocalDateTime.class);assertEquals(java.time.Duration.ofHours(24),java.time.Duration.between(committed,e));expiry=e.toInstant(ZoneOffset.UTC);}}
        // Extend ONLY this fixture's session to isolate payload TTL from the normal 8h session expiry.
        sql(true,"UPDATE sessions SET expires=UTC_TIMESTAMP(6)+INTERVAL 2 DAY WHERE token_hash=?",ExportCsv.hash(token));
        var before=new ManagedStore(at(expiry.minusNanos(1000)),worker::open,auth,lease.epoch);var transfer=before.beginDownload(token,id);before.stream(token,transfer,OutputStream.nullOutputStream());before.finishDownload(transfer,true);
        var boundary=new ManagedStore(at(expiry),worker::open,auth,lease.epoch);assertEquals(EXPIRED,assertThrows(Rejected.class,()->boundary.beginDownload(token,id)).outcome);assertEquals("EXPIRED",boundary.resolve(token,id,null).state());assertTrue(number("SELECT COUNT(*) FROM chunks WHERE request_id=?",id)>0);try(var c=store.open()){assertEquals("COMMITTED",store.entry(c,id,false).state());}
    }

    static Connection loseCommitReply(Connection connection){return (Connection)java.lang.reflect.Proxy.newProxyInstance(Connection.class.getClassLoader(),new Class<?>[]{Connection.class},(proxy,method,args)->{
        try{var value=method.invoke(connection,args);if(method.getName().equals("commit"))throw new SQLException("TEST lost commit acknowledgement","08S01");return value;}catch(java.lang.reflect.InvocationTargetException wrapped){throw wrapped.getCause();}
    });}
    @Test void me19_intentAndReservationCommitAcknowledgementLossRemainUnknownUntilResolved()throws Exception {
        String intent=UUID.randomUUID().toString();try(var c=store.open()){ManagedStore.requestLock(c,intent);assertEquals(UNKNOWN,assertThrows(Rejected.class,()->store.admit(loseCommitReply(c),token,intent,"0".repeat(64))).outcome);assertEquals(UNKNOWN,assertThrows(Rejected.class,()->store.resolve(token,intent,null)).outcome);}assertEquals("FAILED",store.resolve(token,intent,null).state());noBytesOrSuccess(intent);
        String reserved=UUID.randomUUID().toString();try(var c=store.open()){ManagedStore.requestLock(c,reserved);store.admit(c,token,reserved,"0".repeat(64));assertEquals(UNKNOWN,assertThrows(Rejected.class,()->store.reserve(loseCommitReply(c),token,reserved,new ExportCsv.Count(10,"0".repeat(64)),1)).outcome);assertEquals(10,number("SELECT byte_count FROM requests WHERE id=?",reserved));assertEquals(UNKNOWN,assertThrows(Rejected.class,()->store.resolve(token,reserved,null)).outcome);}assertEquals("FAILED",store.resolve(token,reserved,null).state());noBytesOrSuccess(reserved);
    }

}
