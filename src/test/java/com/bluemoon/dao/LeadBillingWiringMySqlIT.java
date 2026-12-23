package com.bluemoon.dao;

import com.bluemoon.models.*;
import com.bluemoon.services.AccessDeniedException;
import com.bluemoon.services.FeeCategorySessionFixture;
import com.bluemoon.services.RoleBasedAuthorizationService;
import com.bluemoon.services.VehicleServiceImpl;
import java.lang.reflect.*;
import java.sql.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import static org.junit.jupiter.api.Assertions.*;

/** Apply official migrations externally to a fresh isolated schema; never substitutes a fixture schema. */
@EnabledIfEnvironmentVariable(named="BLUEMOON_MYSQL_TEST",matches="1")
@Timeout(40)
class LeadBillingWiringMySqlIT {
    private static final Instant AT=Instant.parse("2027-01-01T00:00:00Z");
    private static final String HASH="a".repeat(64);
    private static String url;
    private VehicleDAO dao;
    private static Connection open() throws SQLException {
        Properties p=new Properties();p.setProperty("user",System.getProperty("us022.mysql.user","root"));
        p.setProperty("password",System.getProperty("us022.mysql.password",""));p.setProperty("connectTimeout","5000");
        p.setProperty("socketTimeout","5000");p.setProperty("connectionTimeZone","UTC");
        return DriverManager.getConnection(url,p);
    }
    @BeforeAll static void verifyFixture() throws Exception {
        url=System.getProperty("us022.mysql.url");assertNotNull(url,"Explicit disposable fixture required");
        try(Connection c=open()) {
            assertTrue(c.getCatalog().matches("us022_dev2_[a-zA-Z0-9_]+_test"));
            assertEquals(System.getProperty("us022.mysql.version"),c.getMetaData().getDatabaseProductVersion());
            try(Connection runtime=openRestricted()) { TrustedFixtureGuard.verify(runtime); }
        }
    }
    @BeforeEach void reset() throws Exception {
        try(Connection c=open();Statement s=c.createStatement()) {
            s.execute("SET FOREIGN_KEY_CHECKS=0");
            try {for(String t:List.of("invoice_vehicle_line_sources","invoice_vehicle_line_snapshots","vehicle_mutation_requests",
                    "vehicle_membership_revisions","vehicle_type_revisions","vehicle_identity_revisions","vehicles","vehicle_plate_keys",
                    "invoice_lines","invoices","billing_periods","fee_types"))s.executeUpdate("DELETE FROM "+t);}
            finally{s.execute("SET FOREIGN_KEY_CHECKS=1");}
            s.executeUpdate("UPDATE billing_vehicle_fence SET mutations_enabled=1 WHERE id=1");
            s.executeUpdate("INSERT IGNORE INTO users(id,username,password_hash,ho_ten,role) VALUES(71,'fee-test','unused-test-hash','Fee test','ADMIN')");
            s.executeUpdate("INSERT IGNORE INTO apartments VALUES ('P0001',1,60,'DANG_O'),('P0002',1,60,'DANG_O')");
            s.executeUpdate("INSERT IGNORE INTO households VALUES ('H1','P0001','2020-01-01'),('H2','P0002','2020-01-01')");
        }
        dao=new VehicleDAO(LeadBillingWiringMySqlIT::restrictedConnection,VehicleTxHooks.NOOP);
    }
    private static long number(Connection c,String sql) throws SQLException {try(Statement s=c.createStatement();ResultSet r=s.executeQuery(sql)){r.next();return r.getLong(1);}}
    private long count(String table) throws SQLException {try(Connection c=open()){return number(c,"SELECT COUNT(*) FROM "+table);}}
    private static void sql(String sql) throws SQLException {try(Connection c=open();Statement s=c.createStatement()){s.execute(sql);}}
    private static VehicleViewRow create(VehicleTx tx,UUID request,String raw) throws SQLException {
        tx.acquirePublicationFence();assertTrue(tx.isMutationCapabilityEnabled());
        assertTrue(tx.claimOrLoadRequest(request,"REGISTER",7,1,HASH).isEmpty());
        tx.listIssuedPeriodsLocking();String canonical=VehiclePlate.canonicalize(raw);
        tx.lockPlateKeysOrdered(List.of(canonical));tx.lockHouseholdsOrdered(List.of("H1"));
        var i=tx.appendIdentityRevision(new VehicleIdentityRevision(0,0,canonical,raw,0,null,null,AT),null);
        var t=tx.appendTypeRevision(new VehicleTypeRevision(0,i.vehicleId(),VehicleType.MOTO,AT,null,null,null,AT),null);
        var m=tx.appendMembershipRevision(new VehicleMembershipRevision(0,i.vehicleId(),"H1",AT,null,null,null,AT),null);
        tx.completeRequest(request,i.vehicleId(),i.identityRevisionId(),t.typeRevisionId(),m.membershipRevisionId());
        return new VehicleViewRow(i,t,m);
    }
    private VehicleViewRow create(UUID id,String raw) throws SQLException {return dao.inTransaction(tx->create(tx,id,raw),()->true);}
    private VehicleViewRow replay(VehicleDAO repository,UUID id) throws SQLException {
        return repository.inTransaction(tx->{tx.acquirePublicationFence();return tx.loadImmutableResult(tx.claimOrLoadRequest(id,"REGISTER",7,1,HASH).orElseThrow());},()->true);
    }
    @Test void completedReceiptReplaysExactOriginalAfterDisplayCorrection() throws Exception {
        UUID id=UUID.randomUUID();VehicleViewRow first=create(id,"AB-12.34");
        dao.inTransaction(tx->{tx.acquirePublicationFence();var old=tx.findCurrentIdentityForUpdate(first.identity().vehicleId()).orElseThrow();
            tx.appendIdentityRevision(new VehicleIdentityRevision(0,old.vehicleId(),old.canonicalPlate(),"AB12.34",1,old.identityRevisionId(),VehicleCorrectionReason.PLATE_TYPO,AT.plusSeconds(1)),old.identityRevisionId());return null;},()->true);
        assertEquals(first,replay(dao,id));assertEquals(1,count("vehicle_mutation_requests"));
        assertEquals("AB12.34",dao.listByHousehold("H1").get(0).identity().rawPlate());
    }
    @Test void existingPlateKeyCanBeLockedWithoutNoopUpdate() throws Exception {
        dao.inTransaction(tx->{tx.acquirePublicationFence();tx.lockPlateKeysOrdered(List.of("AB12"));return null;},()->true);
        dao.inTransaction(tx->{tx.acquirePublicationFence();tx.lockPlateKeysOrdered(List.of("AB12","AB12"));return null;},()->true);
        assertEquals(1,count("vehicle_plate_keys"));
    }
    @Test void deniedAdmissionAndAuditFailureRollbackAllWrites() throws Exception {
        assertThrows(AccessDeniedException.class,()->dao.inTransaction(tx->create(tx,UUID.randomUUID(),"AB12"),()->false));
        assertEquals(0,count("vehicles"));assertEquals(0,count("vehicle_mutation_requests"));
        assertThrows(SQLException.class,()->dao.inTransaction(tx->{create(tx,UUID.randomUUID(),"AB12");
            try(Statement s=tx.connection().createStatement()){s.executeUpdate("INSERT INTO missing_required_audit VALUES(1)");}return null;},()->true));
        assertEquals(0,count("vehicle_identity_revisions"));assertEquals(0,count("vehicle_mutation_requests"));
    }
    @Test void pendingClaimCannotCommitAndCapabilityStateIsReadUnderFence() throws Exception {
        assertThrows(SQLException.class,()->dao.inTransaction(tx->{tx.acquirePublicationFence();tx.claimOrLoadRequest(UUID.randomUUID(),"REGISTER",7,1,HASH);return null;},()->true));
        assertEquals(0,count("vehicle_mutation_requests"));sql("UPDATE billing_vehicle_fence SET mutations_enabled=0 WHERE id=1");
        dao.inTransaction(tx->{tx.acquirePublicationFence();assertFalse(tx.isMutationCapabilityEnabled());tx.rollbackOnly();return null;},()->{fail();return true;});
        assertThrows(SQLException.class,()->dao.inTransaction(tx->{tx.acquirePublicationFence();return tx.claimOrLoadRequest(UUID.randomUUID(),"REGISTER",7,1,HASH);},()->true));
        assertEquals(0,count("vehicle_mutation_requests"));
    }
    @Test void duplicateUuidAfterHeldFenceSeesWinnerAndOnlyOneEffect() throws Exception {
        UUID id=UUID.randomUUID();CountDownLatch held=new CountDownLatch(1),release=new CountDownLatch(1),started=new CountDownLatch(1);
        ExecutorService pool=Executors.newFixedThreadPool(2);
        VehicleDAO first=new VehicleDAO(LeadBillingWiringMySqlIT::restrictedConnection,new VehicleTxHooks(){public void afterPendingClaim(){held.countDown();await(release);}});
        try {
            Future<VehicleViewRow> a=pool.submit(()->first.inTransaction(tx->create(tx,id,"AB12"),()->true));assertTrue(held.await(5,TimeUnit.SECONDS));
            Future<VehicleViewRow> b=pool.submit(()->{started.countDown();return replay(dao,id);});assertTrue(started.await(5,TimeUnit.SECONDS));
            awaitFenceWait(); // Observe the actual database wait, not merely a scheduled worker.
            release.countDown();assertEquals(a.get(10,TimeUnit.SECONDS),b.get(10,TimeUnit.SECONDS));
            assertEquals(1,count("vehicles"));assertEquals(1,count("vehicle_mutation_requests"));
        } finally {release.countDown();pool.shutdownNow();assertTrue(pool.awaitTermination(10,TimeUnit.SECONDS));}
    }
    @Test void rrOldSnapshotStillLoadsFreshWinnerAndItsImmutableResult() throws Exception {
        UUID id=UUID.randomUUID();try(Connection stale=open()) {
            stale.setTransactionIsolation(Connection.TRANSACTION_REPEATABLE_READ);stale.setAutoCommit(false);
            assertEquals(0,number(stale,"SELECT COUNT(*) FROM vehicle_mutation_requests"));
            VehicleViewRow first=create(id,"AB12");
            // Deliberately supply an already-snapshotted connection to exercise current ledger/result reads.
            VehicleDAO staleDao=new VehicleDAO(()->stale,VehicleTxHooks.NOOP);
            assertEquals(first,staleDao.inTransaction(tx->{tx.acquirePublicationFence();
                assertEquals(0,number(tx.connection(),"SELECT COUNT(*) FROM vehicle_mutation_requests"),"old RR snapshot must actually remain active");
                return tx.loadImmutableResult(tx.claimOrLoadRequest(id,"REGISTER",7,1,HASH).orElseThrow());},()->true));
        }
    }
    @Test void lostCommitReplyReconcilesUsingFreshConnectionWithoutSecondWrite() throws Exception {
        UUID id=UUID.randomUUID();AtomicInteger opens=new AtomicInteger();
        VehicleDAO lost=new VehicleDAO(()->{
            Connection real=restrictedConnection();opens.incrementAndGet();
            return (Connection)Proxy.newProxyInstance(getClass().getClassLoader(),new Class<?>[]{Connection.class},(p,m,a)->{
                try {Object result=m.invoke(real,a);if(m.getName().equals("commit"))throw new SQLException("lost acknowledgement","08007");return result;}
                catch(InvocationTargetException e){throw e.getCause();}
            });
        },VehicleTxHooks.NOOP);
        assertThrows(SQLException.class,()->lost.inTransaction(tx->create(tx,id,"AB12"),()->true));
        VehicleViewRow recovered=replay(dao,id);assertEquals("AB12",recovered.identity().rawPlate());assertEquals(1,opens.get());
        assertEquals(1,count("vehicles"));assertEquals(1,count("vehicle_mutation_requests"));
    }
    @Test void ambiguousPreCommitDisconnectCanReexecuteOriginalUuidOnFreshConnection() throws Exception {
        UUID id=UUID.randomUUID();
        VehicleDAO disconnected=new VehicleDAO(()->{
            Connection real=restrictedConnection();return (Connection)Proxy.newProxyInstance(getClass().getClassLoader(),new Class<?>[]{Connection.class},(p,m,a)->{
                if(m.getName().equals("commit"))throw new SQLException("connection lost before send","08007");
                try{return m.invoke(real,a);}catch(InvocationTargetException e){throw e.getCause();}
            });
        },VehicleTxHooks.NOOP);
        assertThrows(SQLException.class,()->disconnected.inTransaction(tx->create(tx,id,"AB12"),()->true));
        assertEquals(0,count("vehicles"));assertEquals(0,count("vehicle_mutation_requests"));
        VehicleViewRow retry=create(id,"AB12");assertEquals(retry,replay(dao,id));assertEquals(1,count("vehicles"));
    }
    @Test void failedConcurrentClaimantRollsBackAndWaitingOriginalUuidCanExecute() throws Exception {
        UUID id=UUID.randomUUID();CountDownLatch claimed=new CountDownLatch(1),release=new CountDownLatch(1);
        ExecutorService pool=Executors.newFixedThreadPool(2);
        try {
            Future<?> first=pool.submit(()->dao.inTransaction(tx->{create(tx,id,"AB12");claimed.countDown();await(release);tx.rollbackOnly();return null;},()->true));
            assertTrue(claimed.await(5,TimeUnit.SECONDS));
            Future<VehicleViewRow> second=pool.submit(()->create(id,"AB12"));awaitFenceWait();release.countDown();
            first.get(10,TimeUnit.SECONDS);assertEquals("AB12",second.get(10,TimeUnit.SECONDS).identity().rawPlate());
            assertEquals(1,count("vehicles"));assertEquals(1,count("vehicle_mutation_requests"));
        } finally {release.countDown();pool.shutdownNow();assertTrue(pool.awaitTermination(10,TimeUnit.SECONDS));}
    }
    @Test void boundedConnectionAndDeterministicAfterAdmissionHookDoNotHoldSessionMonitor() throws Exception {
        CountDownLatch admitted=new CountDownLatch(1),release=new CountDownLatch(1);ExecutorService pool=Executors.newFixedThreadPool(2);
        VehicleDAO held=new VehicleDAO(LeadBillingWiringMySqlIT::restrictedConnection,new VehicleTxHooks(){public void afterAdmitCommitBeforeCommit(){admitted.countDown();await(release);}});
        try {
            Future<?> writer=pool.submit(()->held.inTransaction(tx->{tx.acquirePublicationFence();assertEquals(5000,tx.connection().getNetworkTimeout());return null;},()->true));
            assertTrue(admitted.await(5,TimeUnit.SECONDS));
            pool.submit(()->{synchronized(com.bluemoon.services.SessionContext.class){return com.bluemoon.services.SessionContext.getCurrentUser();}}).get(2,TimeUnit.SECONDS);
            release.countDown();writer.get(10,TimeUnit.SECONDS);
        } finally{release.countDown();pool.shutdownNow();assertTrue(pool.awaitTermination(10,TimeUnit.SECONDS));}
    }
    @Test void realHeldFenceTimesOutWithoutLeakingRequestOrConnection() throws Exception {
        ExecutorService pool=Executors.newSingleThreadExecutor();
        try(Connection blocker=open()) {
            blocker.setAutoCommit(false);
            try(Statement s=blocker.createStatement();ResultSet r=s.executeQuery("SELECT id FROM billing_vehicle_fence WHERE id=1 FOR UPDATE")){assertTrue(r.next());}
            try {
                Future<?> blocked=pool.submit(()->dao.inTransaction(tx->create(tx,UUID.randomUUID(),"AB12"),()->true));
                ExecutionException failure=assertThrows(ExecutionException.class,()->blocked.get(8,TimeUnit.SECONDS));
                assertInstanceOf(SQLException.class,failure.getCause());
            } finally {blocker.rollback();}
        } finally {pool.shutdownNow();assertTrue(pool.awaitTermination(10,TimeUnit.SECONDS));}
        assertEquals(0,count("vehicle_mutation_requests"));assertEquals(0,count("vehicles"));
        assertNotNull(create(UUID.randomUUID(),"CD34"));
    }
    @Test void officialTriggersRejectSelfReferenceAndPayloadMutationAndRepeatedRetirement() throws Exception {
        VehicleViewRow row=create(UUID.randomUUID(),"AB12");long v=row.identity().vehicleId();
        String[] tables={"vehicle_identity_revisions","vehicle_type_revisions","vehicle_membership_revisions"};
        String[] keys={"identity_revision_id","type_revision_id","membership_revision_id"};
        long[] ids={row.identity().identityRevisionId(),row.typeRevision().typeRevisionId(),row.membershipRevision().membershipRevisionId()};
        String[] payloads={"raw_plate='CHANGED'","vehicle_type='CAR'","ma_ho='H2'"};
        for(int n=0;n<tables.length;n++) {
            int i=n;assertThrows(SQLException.class,()->sql("UPDATE "+tables[i]+" SET "+payloads[i]+" WHERE "+keys[i]+"="+ids[i]));
            sql("UPDATE "+tables[i]+" SET superseded_at=UTC_TIMESTAMP(6) WHERE "+keys[i]+"="+ids[i]);
            assertThrows(SQLException.class,()->sql("UPDATE "+tables[i]+" SET superseded_at=UTC_TIMESTAMP(6) WHERE "+keys[i]+"="+ids[i]));
            assertThrows(SQLException.class,()->sql("UPDATE "+tables[i]+" SET supersedes_revision_id="+ids[i]+" WHERE "+keys[i]+"="+ids[i]));
        }
        assertTrue(assertThrows(SQLException.class,()->sql("INSERT INTO vehicle_identity_revisions(identity_revision_id,vehicle_id,canonical_plate,raw_plate,vehicle_version,supersedes_revision_id,created_at) VALUES(900001,"+v+",'AB12','AB12',2,900001,UTC_TIMESTAMP(6))")).getMessage().contains("US022_SELF_SUPERSEDE_FORBIDDEN"));
        assertTrue(assertThrows(SQLException.class,()->sql("INSERT INTO vehicle_type_revisions(type_revision_id,vehicle_id,vehicle_type,valid_from,supersedes_revision_id,created_at) VALUES(900002,"+v+",'CAR','2027-01-01',900002,UTC_TIMESTAMP(6))")).getMessage().contains("US022_SELF_SUPERSEDE_FORBIDDEN"));
        assertTrue(assertThrows(SQLException.class,()->sql("INSERT INTO vehicle_membership_revisions(membership_revision_id,vehicle_id,ma_ho,valid_from,supersedes_revision_id,created_at) VALUES(900003,"+v+",'H1','2027-01-01',900003,UTC_TIMESTAMP(6))")).getMessage().contains("US022_SELF_SUPERSEDE_FORBIDDEN"));
    }
    @Test void sameVehicleCompositeFksRejectForeignRevisionsAndBranching() throws Exception {
        VehicleViewRow a=create(UUID.randomUUID(),"AB12"),b=create(UUID.randomUUID(),"CD34");
        assertThrows(SQLException.class,()->sql("UPDATE vehicle_mutation_requests SET result_type_revision_id="+b.typeRevision().typeRevisionId()+" WHERE vehicle_id="+a.identity().vehicleId()));
        assertThrows(SQLException.class,()->sql("INSERT INTO vehicle_identity_revisions(vehicle_id,canonical_plate,raw_plate,vehicle_version,supersedes_revision_id,created_at) VALUES("+b.identity().vehicleId()+",'CD34','CD34',1,"+a.identity().identityRevisionId()+",UTC_TIMESTAMP(6))"));
        dao.inTransaction(tx->{tx.acquirePublicationFence();var old=a.identity();tx.appendIdentityRevision(new VehicleIdentityRevision(0,old.vehicleId(),"AB12","AB-12",1,old.identityRevisionId(),null,AT.plusSeconds(1)),old.identityRevisionId());return null;},()->true);
        assertThrows(SQLException.class,()->sql("INSERT INTO vehicle_identity_revisions(vehicle_id,canonical_plate,raw_plate,vehicle_version,supersedes_revision_id,created_at) VALUES("+a.identity().vehicleId()+",'AB12','AB12',2,"+a.identity().identityRevisionId()+",UTC_TIMESTAMP(6))"));
    }
    @Test void retirementCannotAlsoChangeImmutableRawPlateCase() throws Exception {
        VehicleViewRow row=create(UUID.randomUUID(),"AB12");
        assertThrows(SQLException.class,()->sql("UPDATE vehicle_identity_revisions SET raw_plate='ab12',superseded_at=UTC_TIMESTAMP(6) WHERE identity_revision_id="+row.identity().identityRevisionId()),
                "QA-DDL-01: case-insensitive comparison must not admit payload changes during retirement");
    }
    @Test void retirementCannotAlsoChangeImmutableHouseholdCase() throws Exception {
        VehicleViewRow row=create(UUID.randomUUID(),"AB12");
        assertThrows(SQLException.class,()->sql("UPDATE vehicle_membership_revisions SET ma_ho='h1',superseded_at=UTC_TIMESTAMP(6) WHERE membership_revision_id="+row.membershipRevision().membershipRevisionId()),
                "QA-DDL-01: stored membership payload must remain byte-identical during retirement");
    }
    @Test void sourceRefsUseCallerSnapshotAndRejectAmbiguousOrMissingType() throws Exception {
        VehicleViewRow row=create(UUID.randomUUID(),"AB12");
        try(Connection c=open()) {
            c.setTransactionIsolation(Connection.TRANSACTION_REPEATABLE_READ);c.setAutoCommit(false);
            var sources=dao.loadVerifiedSources(c,AT,"fixture-v1");
            var h1=(VehicleBillingSource.Verified)sources.get("H1");assertEquals(1,h1.motoCount());
            assertEquals(row.identity().identityRevisionId(),h1.motoRefs().get(0).identityRevisionId());
            assertEquals(0,((VehicleBillingSource.Verified)sources.get("H2")).motoCount());c.rollback();
        }
        sql("UPDATE vehicle_type_revisions SET superseded_at=UTC_TIMESTAMP(6)");
        try(Connection c=open()) {c.setTransactionIsolation(Connection.TRANSACTION_REPEATABLE_READ);c.setAutoCommit(false);
            assertInstanceOf(VehicleBillingSource.IncompleteData.class,dao.loadVerifiedSources(c,AT,"fixture-v1").get("H1"));c.rollback();}
    }
    @Test void duplicateUuidNeverOverwritesOriginalActorActionOrPayload() throws Exception {
        UUID id=UUID.randomUUID();create(id,"AB12");
        dao.inTransaction(tx->{tx.acquirePublicationFence();MutationReceipt receipt=tx.claimOrLoadRequest(id,"CORRECT",99,2,"b".repeat(64)).orElseThrow();
            assertEquals("REGISTER",receipt.actionKind());assertEquals(7,receipt.actorUserId());assertEquals(1,receipt.payloadVersion());assertEquals(HASH,receipt.payloadSha256());
            tx.rollbackOnly();return null;},()->true);
        assertEquals(1,count("vehicle_mutation_requests"));
    }
    @Test void officialInvoiceSourceCompositeFksRejectEachForeignVehicleRevision() throws Exception {
        VehicleViewRow a=create(UUID.randomUUID(),"AB12"),b=create(UUID.randomUUID(),"CD34");
        sql("INSERT IGNORE INTO users(id,username,password_hash,ho_ten,role) VALUES(7,'vehicle-it','x','Synthetic','ADMIN')");
        sql("INSERT INTO fee_types(ma_loai_thu,ten_loai_thu,loai_thu,phuong_thuc_tinh,so_tien_mac_dinh) VALUES('MOTO','Synthetic','BAT_BUOC','THEO_XE_MAY',100000)");
        sql("INSERT INTO billing_periods(ky_thu,han_nop,created_by,created_at) VALUES('2027-01','2027-01-31',7,UTC_TIMESTAMP(6))");
        sql("INSERT INTO invoices(ma_hoa_don,ky_thu,ma_ho,so_can_ho,dien_tich,so_nhan_khau,tong_tien,han_nop,created_at) VALUES('I1','2027-01','H1','P0001',60,1,100000,'2027-01-31',UTC_TIMESTAMP(6))");
        sql("INSERT INTO invoice_lines VALUES('I1','MOTO','Synthetic','THEO_XE_MAY',1,100000,'2027-01-01',100000)");
        sql("INSERT INTO invoice_vehicle_line_snapshots VALUES('I1','MOTO','MOTO','2027-01-01','fixture-v1',1)");
        long[] good={a.identity().identityRevisionId(),a.typeRevision().typeRevisionId(),a.membershipRevision().membershipRevisionId()};
        long[] foreign={b.identity().identityRevisionId(),b.typeRevision().typeRevisionId(),b.membershipRevision().membershipRevisionId()};
        for(int i=0;i<3;i++) {
            long[] ids=good.clone();ids[i]=foreign[i];
            assertThrows(SQLException.class,()->sql("INSERT INTO invoice_vehicle_line_sources VALUES('I1','MOTO',"+a.identity().vehicleId()+","+ids[0]+","+ids[1]+","+ids[2]+")"));
        }
        sql("INSERT INTO invoice_vehicle_line_sources VALUES('I1','MOTO',"+a.identity().vehicleId()+","+good[0]+","+good[1]+","+good[2]+")");
        assertEquals(1,count("invoice_vehicle_line_sources"));
        // Persistence isolation only: retained invoice references must never resolve through current rows.
        // This does not authorize a Service correction affecting an issued cutoff.
        dao.inTransaction(tx->{tx.acquirePublicationFence();var old=a.identity();
            tx.appendIdentityRevision(new VehicleIdentityRevision(0,old.vehicleId(),old.canonicalPlate(),"AB-12",1,
                    old.identityRevisionId(),VehicleCorrectionReason.PLATE_TYPO,AT.plusSeconds(1)),old.identityRevisionId());return null;},()->true);
        try(Connection c=open();Statement s=c.createStatement();ResultSet r=s.executeQuery("SELECT i.raw_plate,i.vehicle_version,t.vehicle_type,m.ma_ho,v.vehicle_count "
                +"FROM invoice_vehicle_line_sources x JOIN vehicle_identity_revisions i ON i.identity_revision_id=x.identity_revision_id AND i.vehicle_id=x.vehicle_id "
                +"JOIN vehicle_type_revisions t ON t.type_revision_id=x.type_revision_id AND t.vehicle_id=x.vehicle_id "
                +"JOIN vehicle_membership_revisions m ON m.membership_revision_id=x.membership_revision_id AND m.vehicle_id=x.vehicle_id "
                +"JOIN invoice_vehicle_line_snapshots v ON v.ma_hoa_don=x.ma_hoa_don AND v.ma_loai_thu=x.ma_loai_thu WHERE x.ma_hoa_don='I1'")) {
            assertTrue(r.next());assertEquals("AB12",r.getString(1));assertEquals(0,r.getLong(2));
            assertEquals("MOTO",r.getString(3));assertEquals("H1",r.getString(4));assertEquals(1,r.getInt(5));assertFalse(r.next());
        }
    }
    // Real Service -> DAO -> official audit procedure. Operator fixture credentials only.
    private static final Instant SERVICE_FROM=Instant.parse("2030-01-01T00:00:00Z");
    private static final Instant SERVICE_END=Instant.parse("2030-02-01T00:00:00Z");
    @AfterEach void clearServiceSession() { FeeCategorySessionFixture.use(null); }
    private VehicleServiceImpl service(VehicleDAO repository) {
        FeeCategorySessionFixture.use(Role.ADMIN);
        return new VehicleServiceImpl(repository,new RoleBasedAuthorizationService(null),
                Clock.fixed(Instant.parse("2029-01-01T00:00:00Z"),ZoneOffset.UTC));
    }
    private static VehicleViewRow successful(VehicleResult<VehicleViewRow> result) {
        assertEquals(VehicleResult.Status.SUCCESS,result.status());return result.payload();
    }
    private static long auditCount(UUID id) throws SQLException {
        try(Connection c=open();PreparedStatement s=c.prepareStatement("SELECT COUNT(*) FROM audit_logs WHERE JSON_UNQUOTE(JSON_EXTRACT(after_data,'$.request_id'))=?")) {
            s.setString(1,id.toString());try(ResultSet r=s.executeQuery()){r.next();return r.getLong(1);}
        }
    }
    @Test void sameCanonicalCorrectionPersistsSevenAuditKeysAndReplaysOriginalResponses() throws Exception {
        var svc=service(dao);var original=new VehicleRegisterRequest(UUID.randomUUID(),"REAL-11",VehicleType.MOTO,"H1",SERVICE_FROM,null);
        var first=successful(svc.register(original));
        var correction=new VehicleCorrectRequest(UUID.randomUUID(),first.identity().vehicleId(),first.identity().vehicleVersion(),
                first.identity().identityRevisionId(),first.typeRevision().typeRevisionId(),first.membershipRevision().membershipRevisionId(),
                "REAL11",VehicleType.MOTO,"H1",SERVICE_FROM,null,VehicleCorrectionReason.PLATE_TYPO);
        var corrected=successful(svc.correct(correction));assertEquals(first.identity().vehicleId(),corrected.identity().vehicleId());
        assertEquals("REAL-11",successful(svc.register(original)).identity().rawPlate());
        assertEquals(first,successful(svc.register(original)));assertEquals(corrected,successful(svc.correct(correction)));
        assertEquals(1,auditCount(original.requestId()));assertEquals(1,auditCount(correction.requestId()));
        try(Connection c=open();PreparedStatement q=c.prepareStatement("SELECT actor_user_id,action,JSON_LENGTH(after_data),"
                +"JSON_UNQUOTE(JSON_EXTRACT(after_data,'$.action_kind')),JSON_UNQUOTE(JSON_EXTRACT(after_data,'$.vehicle_id')),"
                +"JSON_UNQUOTE(JSON_EXTRACT(after_data,'$.identity_revision_id')),JSON_UNQUOTE(JSON_EXTRACT(after_data,'$.type_revision_id')),"
                +"JSON_UNQUOTE(JSON_EXTRACT(after_data,'$.membership_revision_id')),JSON_UNQUOTE(JSON_EXTRACT(after_data,'$.reason_code')),after_data "
                +"FROM audit_logs WHERE JSON_UNQUOTE(JSON_EXTRACT(after_data,'$.request_id'))=?")) {
            q.setString(1,correction.requestId().toString());try(ResultSet r=q.executeQuery()) {
                assertTrue(r.next());assertEquals(71,r.getLong(1));assertEquals("VEHICLE_CORRECT",r.getString(2));assertEquals(7,r.getInt(3));
                assertEquals("CORRECT",r.getString(4));assertEquals(corrected.identity().vehicleId(),Long.parseLong(r.getString(5)));
                assertEquals(corrected.identity().identityRevisionId(),Long.parseLong(r.getString(6)));
                assertEquals(corrected.typeRevision().typeRevisionId(),Long.parseLong(r.getString(7)));
                assertEquals(corrected.membershipRevision().membershipRevisionId(),Long.parseLong(r.getString(8)));
                assertEquals("PLATE_TYPO",r.getString(9));assertFalse(r.getString(10).contains("REAL"));assertFalse(r.next());
            }
        }
    }
    @Test void realAuditInsertThenFailureRollsBackDomainLedgerAndAudit() throws Exception {
        FeeCategorySessionFixture.use(Role.ADMIN);UUID id=UUID.randomUUID();AtomicBoolean wrote=new AtomicBoolean();
        var svc=new VehicleServiceImpl(dao,new RoleBasedAuthorizationService(null),Clock.systemUTC(),VehicleTxHooks.NOOP,(tx,entry)->{
            AuditLogDAO.insert(tx.connection(),entry);wrote.set(true);assertEquals(0,auditCount(id),"fresh reader cannot see uncommitted audit");
            throw new SQLException("DETERMINISTIC_AFTER_AUDIT_FAILURE");
        });
        assertEquals(VehicleResult.Status.AUDIT_ERROR,svc.register(new VehicleRegisterRequest(id,"FAIL11",VehicleType.MOTO,"H1",SERVICE_FROM,null)).status());
        assertTrue(wrote.get());assertEquals(0,auditCount(id));assertEquals(0,count("vehicles"));assertEquals(0,count("vehicle_mutation_requests"));
    }
    @Test void deniedAdmissionAfterRealAuditRollsBackAllEffects() throws Exception {
        FeeCategorySessionFixture.use(Role.ADMIN);UUID id=UUID.randomUUID();
        var svc=new VehicleServiceImpl(dao,new RoleBasedAuthorizationService(null),Clock.systemUTC(),
                new VehicleTxHooks(){public void beforeAdmitCommit(){FeeCategorySessionFixture.use(null);}},
                (tx,entry)->AuditLogDAO.insert(tx.connection(),entry));
        assertThrows(AccessDeniedException.class,()->svc.register(new VehicleRegisterRequest(id,"DENY11",VehicleType.MOTO,"H1",SERVICE_FROM,null)));
        assertEquals(0,auditCount(id));assertEquals(0,count("vehicles"));assertEquals(0,count("vehicle_mutation_requests"));
    }
    @Test void sameHouseholdTransferHasAdjacentMembershipsAndExactReplay() throws Exception {
        var svc=service(dao);var request=new VehicleRegisterRequest(UUID.randomUUID(),"SAME11",VehicleType.MOTO,"H1",SERVICE_FROM,null);
        var first=successful(svc.register(request));var move=new VehicleTransferRequest(UUID.randomUUID(),first.identity().vehicleId(),
                first.identity().vehicleVersion(),first.identity().identityRevisionId(),first.membershipRevision().membershipRevisionId(),"H1",SERVICE_END);
        var result=successful(svc.transfer(move));assertEquals("H1",result.membershipRevision().maHo());assertEquals(SERVICE_END,result.membershipRevision().validFrom());
        assertEquals(result,successful(svc.transfer(move)));assertEquals(first,successful(svc.register(request)));
        assertEquals(1,auditCount(move.requestId()));assertEquals(3,count("vehicle_membership_revisions"));
    }
    @Test void v13FiniteRegistrationReuseKeepsIdentityHistoryAndOriginalReplay() throws Exception { verifyReuse(SERVICE_END,false); }
    @Test void v13EndOpenRegistrationThenReuseKeepsIdentityHistoryAndOriginalReplay() throws Exception { verifyReuse(null,true); }
    private void verifyReuse(Instant originalTo,boolean explicitlyEnd) throws Exception {
        var svc=service(dao);var original=new VehicleRegisterRequest(UUID.randomUUID(),"REUSE-11",VehicleType.MOTO,"H1",SERVICE_FROM,originalTo);
        var first=successful(svc.register(original));VehicleViewRow ended=first;
        if(explicitlyEnd)ended=successful(svc.endMembership(new VehicleEndRequest(UUID.randomUUID(),first.identity().vehicleId(),
                first.identity().vehicleVersion(),first.identity().identityRevisionId(),first.membershipRevision().membershipRevisionId(),SERVICE_END)));
        var reuse=new VehicleRegisterRequest(UUID.randomUUID(),"REUSE11",VehicleType.CAR,"H2",SERVICE_END,null);
        var result=svc.register(reuse);assertEquals(first,successful(svc.register(original)),"original response survives later revisions");
        var reused=successful(result);assertEquals(first.identity().vehicleId(),reused.identity().vehicleId());
        assertEquals(ended.identity().vehicleVersion()+1,reused.identity().vehicleVersion());assertEquals(1,count("vehicles"));
        assertEquals(reused,successful(svc.register(reuse)));assertEquals(1,auditCount(reuse.requestId()));
        assertEquals(first.typeRevision().type(),VehicleType.MOTO);assertEquals(VehicleType.CAR,reused.typeRevision().type());
    }
    @Test void serviceUnknownAfterRealCommitReconcilesWithoutDuplicateAuditOrDomain() throws Exception {
        FeeCategorySessionFixture.use(Role.ADMIN);AtomicBoolean lose=new AtomicBoolean(true);
        var lost=new VehicleDAO(()->{Connection real=restrictedConnection();return (Connection)Proxy.newProxyInstance(getClass().getClassLoader(),new Class<?>[]{Connection.class},(p,m,a)->{
            try{Object result=m.invoke(real,a);if(m.getName().equals("commit")&&lose.getAndSet(false))throw new SQLException("LOST_COMMIT_REPLY","08007");return result;}
            catch(InvocationTargetException e){throw e.getCause();}
        });},VehicleTxHooks.NOOP);
        var svc=new VehicleServiceImpl(lost,new RoleBasedAuthorizationService(null),Clock.systemUTC());
        var request=new VehicleRegisterRequest(UUID.randomUUID(),"LOST11",VehicleType.MOTO,"H1",SERVICE_FROM,null);
        assertEquals(VehicleResult.Status.UNKNOWN,svc.register(request).status());assertEquals(1,auditCount(request.requestId()));
        var result=successful(svc.register(request));assertEquals(result,successful(svc.register(request)));
        assertEquals(1,auditCount(request.requestId()));assertEquals(1,count("vehicles"));assertEquals(1,count("vehicle_mutation_requests"));
    }
    private static Connection openRestricted() throws Exception {
        Properties properties=new Properties();
        try(var reader=java.nio.file.Files.newBufferedReader(java.nio.file.Path.of(System.getProperty("us022.scoped.properties")))) {properties.load(reader);}
        assertEquals("VERIFY_IDENTITY",properties.getProperty("sslMode"));
        return DriverManager.getConnection(url,properties);
    }
    private static Connection restrictedConnection() throws SQLException {
        try{return openRestricted();}catch(SQLException e){throw e;}catch(Exception e){throw new SQLException("Scoped fixture unavailable",e);}
    }
    @Test void publishedRestrictedDesktopExecutesServiceAuditAndAtomicRollback() throws Exception {
        var restricted=new VehicleDAO(LeadBillingWiringMySqlIT::restrictedConnection,VehicleTxHooks.NOOP);var svc=service(restricted);
        var original=new VehicleRegisterRequest(UUID.randomUUID(),"SCOPE-11",VehicleType.MOTO,"H1",SERVICE_FROM,null);
        var first=successful(svc.register(original));
        var correction=new VehicleCorrectRequest(UUID.randomUUID(),first.identity().vehicleId(),first.identity().vehicleVersion(),
                first.identity().identityRevisionId(),first.typeRevision().typeRevisionId(),first.membershipRevision().membershipRevisionId(),
                "SCOPE11",VehicleType.MOTO,"H1",SERVICE_FROM,null,VehicleCorrectionReason.PLATE_TYPO);
        var corrected=successful(svc.correct(correction));assertEquals(first,successful(svc.register(original)));
        try(Connection c=openRestricted();PreparedStatement q=c.prepareStatement("SELECT JSON_LENGTH(after_data) FROM audit_logs WHERE JSON_UNQUOTE(JSON_EXTRACT(after_data,'$.request_id'))=?")) {
            q.setString(1,correction.requestId().toString());try(ResultSet r=q.executeQuery()){assertTrue(r.next());assertEquals(7,r.getInt(1));}
        }
        UUID failed=UUID.randomUUID();var failing=new VehicleServiceImpl(restricted,new RoleBasedAuthorizationService(null),Clock.systemUTC(),VehicleTxHooks.NOOP,(tx,e)->{
            AuditLogDAO.insert(tx.connection(),e);throw new SQLException("AFTER_REAL_SCOPED_AUDIT");
        });
        assertEquals(VehicleResult.Status.AUDIT_ERROR,failing.register(new VehicleRegisterRequest(failed,"FAILSCOPE",VehicleType.MOTO,"H2",SERVICE_FROM,null)).status());
        assertEquals(0,auditCount(failed));assertEquals(1,count("vehicles"));assertEquals(2,count("vehicle_mutation_requests"));
        assertEquals(corrected,successful(svc.correct(correction)));
    }
    @Test void restrictedUuidConcurrencyAndLostCommitUseFreshScopedConnections() throws Exception {
        var restricted=new VehicleDAO(LeadBillingWiringMySqlIT::restrictedConnection,VehicleTxHooks.NOOP);
        CountDownLatch claimed=new CountDownLatch(1),release=new CountDownLatch(1);UUID id=UUID.randomUUID();ExecutorService pool=Executors.newFixedThreadPool(2);
        var held=new VehicleDAO(LeadBillingWiringMySqlIT::restrictedConnection,new VehicleTxHooks(){public void afterPendingClaim(){claimed.countDown();await(release);}});
        try {
            Future<VehicleViewRow> first=pool.submit(()->held.inTransaction(tx->create(tx,id,"SCOPED12"),()->true));assertTrue(claimed.await(5,TimeUnit.SECONDS));
            Future<VehicleViewRow> second=pool.submit(()->replay(restricted,id));awaitFenceWait();release.countDown();assertEquals(first.get(10,TimeUnit.SECONDS),second.get(10,TimeUnit.SECONDS));
        } finally {release.countDown();pool.shutdownNow();assertTrue(pool.awaitTermination(10,TimeUnit.SECONDS));}
        AtomicBoolean lose=new AtomicBoolean(true);AtomicInteger opens=new AtomicInteger();
        var lost=new VehicleDAO(()->{Connection real=restrictedConnection();opens.incrementAndGet();return (Connection)Proxy.newProxyInstance(getClass().getClassLoader(),new Class<?>[]{Connection.class},(p,m,a)->{
            try{Object result=m.invoke(real,a);if(m.getName().equals("commit")&&lose.getAndSet(false))throw new SQLException("SCOPED_LOST_REPLY","08007");return result;}
            catch(InvocationTargetException e){throw e.getCause();}
        });},VehicleTxHooks.NOOP);
        var svc=service(lost);var request=new VehicleRegisterRequest(UUID.randomUUID(),"SCOPED13",VehicleType.MOTO,"H2",SERVICE_FROM,null);
        assertEquals(VehicleResult.Status.UNKNOWN,svc.register(request).status());assertEquals(1,auditCount(request.requestId()));
        var result=successful(svc.register(request));assertEquals(result,successful(svc.register(request)));assertEquals(3,opens.get());
        assertEquals(1,auditCount(request.requestId()));assertEquals(2,count("vehicles"));
    }
    @Test void actualRestrictedBillingTransactionMustWaitForPublicationFence() throws Exception {
        ExecutorService pool=Executors.newSingleThreadExecutor();
        try(Connection holder=openRestricted()) {
            holder.setAutoCommit(false);try(Statement s=holder.createStatement();ResultSet r=s.executeQuery("SELECT id FROM billing_vehicle_fence WHERE id=1 FOR UPDATE")){assertTrue(r.next());}
            try {
                var billing=new BillingDAO(LeadBillingWiringMySqlIT::restrictedConnection,new com.bluemoon.services.SessionAuditTrail());
                Future<?> publication=pool.submit(()->billing.inTransaction(tx->{tx.acquireFence();tx.rollbackOnly();return null;}));
                long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(4);boolean waiting=false;
                try(Connection observer=open()) {
                    while(System.nanoTime()<deadline) {
                        if(publication.isDone()){publication.get();fail("Actual BillingDAO returned from acquireFence while restricted holder still owns fence");}
                        if(number(observer,"SELECT COUNT(*) FROM performance_schema.data_lock_waits w JOIN performance_schema.data_locks l ON l.ENGINE_LOCK_ID=w.REQUESTING_ENGINE_LOCK_ID WHERE l.OBJECT_SCHEMA=DATABASE() AND l.OBJECT_NAME='billing_vehicle_fence'")>0){waiting=true;break;}
                    }
                }
                assertTrue(waiting,"Actual billing publication must participate in fence");holder.rollback();publication.get(10,TimeUnit.SECONDS);
            }finally{holder.rollback();pool.shutdownNow();assertTrue(pool.awaitTermination(10,TimeUnit.SECONDS));}
        }
    }

    private void billingSetup(boolean enabled,String activation) throws Exception {
        sql("SET FOREIGN_KEY_CHECKS=0");
        try(Connection c=open();Statement st=c.createStatement()) {
            st.execute("SET FOREIGN_KEY_CHECKS=0");st.executeUpdate("DELETE FROM fee_rates");st.executeUpdate("DELETE FROM fee_types");
            st.executeUpdate("DELETE FROM vehicle_billing_config");
            st.executeUpdate("INSERT INTO vehicle_billing_config VALUES(1,'"+activation+"',"+(enabled?1:0)+",'lead-v1','MOTO','CAR','LEGACY',UTC_TIMESTAMP(6))");
            st.executeUpdate("INSERT INTO fee_types(ma_loai_thu,ten_loai_thu,loai_thu,phuong_thuc_tinh,trang_thai) VALUES ('MOTO','Moto synthetic','BAT_BUOC','THEO_XE_MAY','DANG_AP_DUNG'),('CAR','Car synthetic','BAT_BUOC','THEO_O_TO','DANG_AP_DUNG'),('LEGACY','Legacy synthetic','BAT_BUOC','THEO_CAN_HO','DANG_AP_DUNG')");
            st.executeUpdate("INSERT INTO fee_rates(ma_loai_thu,don_gia,ngay_ap_dung) VALUES ('MOTO',100,'2020-01-01'),('CAR',500,'2020-01-01'),('LEGACY',50,'2020-01-01')");
            st.execute("SET FOREIGN_KEY_CHECKS=1");
        }
        successful(service(dao).register(new VehicleRegisterRequest(UUID.randomUUID(),"WIRE-11",VehicleType.MOTO,"H1",Instant.parse("2029-12-31T17:00:00Z"),null)));
    }
    private com.bluemoon.services.BillingServiceImpl billingService() {
        return new com.bluemoon.services.BillingServiceImpl(new BillingDAO(LeadBillingWiringMySqlIT::restrictedConnection),Clock.fixed(Instant.parse("2030-01-15T00:00:00Z"),ZoneOffset.UTC));
    }
    @Test void activeBillingMustLoadVerifiedVehicleSources() throws Exception {
        billingSetup(true,"2030-01");
        new BillingDAO(LeadBillingWiringMySqlIT::restrictedConnection).inTransaction(tx->{tx.acquireFence();
            assertTrue(tx.loadVehicleBillingConfig().orElseThrow().featureEnabled());
            var inputs=tx.loadInputs(YearMonth.of(2030,1));
            assertTrue(inputs.households().stream().allMatch(h->h.vehicleSource() instanceof VehicleBillingSource.Verified),"Active configuration must load Verified sources, including verified zero");
            tx.rollbackOnly();return null;});
    }
    @Test void missingEffectiveTypeFailsClosedInsteadOfOmittingVehicle() throws Exception {
        billingSetup(true,"2030-01");
        sql("UPDATE vehicle_type_revisions SET superseded_at=UTC_TIMESTAMP(6) WHERE superseded_at IS NULL");
        assertIncompleteBillingSource();
    }
    @Test void missingIdentityFailsClosedInsteadOfOmittingVehicle() throws Exception {
        billingSetup(true,"2030-01");
        sql("UPDATE vehicle_identity_revisions SET superseded_at=UTC_TIMESTAMP(6) WHERE superseded_at IS NULL");
        assertIncompleteBillingSource();
    }
    @Test void overlappingTypesAndMembershipsCannotDoubleCount() throws Exception {
        for(String table:List.of("vehicle_type_revisions","vehicle_membership_revisions")) {
            reset();billingSetup(true,"2030-01");
            String columns=table.contains("type")?"vehicle_id,vehicle_type,valid_from,valid_to,created_at":"vehicle_id,ma_ho,valid_from,valid_to,created_at";
            sql("INSERT INTO "+table+"("+columns+") SELECT "+columns+" FROM "+table+" WHERE superseded_at IS NULL");
            assertIncompleteBillingSource();
        }
    }
    @Test void activeFeeMappingMustMatchCategoryAndCannotSuppressLegacyWhenIncomplete() throws Exception {
        billingSetup(true,"2030-01");
        sql("UPDATE fee_types SET phuong_thuc_tinh='THEO_CAN_HO' WHERE ma_loai_thu='MOTO'");
        assertIncompleteBillingSource();
        new BillingDAO(LeadBillingWiringMySqlIT::restrictedConnection).inTransaction(tx->{
            tx.acquireFence();var inputs=tx.loadInputs(YearMonth.of(2030,1));
            assertTrue(inputs.fees().stream().anyMatch(f->f.maKhoanThu().equals("LEGACY")));
            tx.rollbackOnly();return null;
        });
    }
    @Test void activeCutoffIsInclusiveAndDuplicateDoesNotRewriteIssuedSources() throws Exception {
        billingSetup(true,"2030-01");
        assertEquals(com.bluemoon.services.BillingResult.Status.SUCCESS,billingService().generatePeriod("2030-01").status());
        long sources=count("invoice_vehicle_line_sources");assertEquals(1,sources);
        long snapshots=count("invoice_vehicle_line_snapshots");assertTrue(snapshots>0);
        FeeCategorySessionFixture.use(Role.ADMIN);
        assertEquals(com.bluemoon.services.BillingResult.Status.DUPLICATE,billingService().generatePeriod("2030-01").status());
        assertEquals(sources,count("invoice_vehicle_line_sources"));assertEquals(snapshots,count("invoice_vehicle_line_snapshots"));
    }
    private void assertIncompleteBillingSource() throws Exception {
        new BillingDAO(LeadBillingWiringMySqlIT::restrictedConnection).inTransaction(tx->{
            tx.acquireFence();var inputs=tx.loadInputs(YearMonth.of(2030,1));
            assertTrue(inputs.households().stream().allMatch(h->h.vehicleSource() instanceof VehicleBillingSource.IncompleteData));
            tx.rollbackOnly();return null;
        });
    }
    @Test void activeGeneratePeriodMustPersistVehicleSourcesAndReplaceLegacy() throws Exception {
        billingSetup(true,"2030-01");var result=billingService().generatePeriod("2030-01");
        System.out.println("BILLING_WIRING activeGenerate="+result.status());
        assertEquals(com.bluemoon.services.BillingResult.Status.SUCCESS,result.status(),"Real billing activation must generate vehicle charges");
        assertTrue(count("invoice_vehicle_line_sources")>0,"Issued vehicle charges require immutable source references");
        try(Connection c=open()){assertEquals(0,number(c,"SELECT COUNT(*) FROM invoice_lines WHERE ma_loai_thu='LEGACY'"));}
    }
    @Test void preactivationMustKeepLegacyAndAvoidVehicleFees() throws Exception {
        billingSetup(true,"2030-02");var result=billingService().generatePeriod("2030-01");
        System.out.println("BILLING_WIRING preactivationGenerate="+result.status());
        assertEquals(com.bluemoon.services.BillingResult.Status.SUCCESS,result.status(),"Preactivation retains legacy billing");
        assertEquals(0,count("invoice_vehicle_line_sources"));
    }
    @Test void disabledConfigurationMustKeepLegacyBilling() throws Exception {
        billingSetup(false,"2030-01");var result=billingService().generatePeriod("2030-01");
        assertEquals(com.bluemoon.services.BillingResult.Status.SUCCESS,result.status(),"Disabled configuration must keep legacy path");
    }
    @Test void missingConfigurationMustNotSilentlyLoadInactiveSources() throws Exception {
        billingSetup(true,"2030-01");sql("DELETE FROM vehicle_billing_config");
        new BillingDAO(LeadBillingWiringMySqlIT::restrictedConnection).inTransaction(tx->{tx.acquireFence();
            var inputs=tx.loadInputs(YearMonth.of(2030,1));
            assertTrue(inputs.households().stream().allMatch(h->h.vehicleSource() instanceof VehicleBillingSource.IncompleteData),"Missing active config cannot be treated as valid Inactive");tx.rollbackOnly();return null;});
    }
    @Test void reuseClosesTypeAndMembershipAtExactBoundary() throws Exception {
        FeeCategorySessionFixture.use(Role.ADMIN);var svc=service(dao);
        var first=successful(svc.register(new VehicleRegisterRequest(UUID.randomUUID(),"EDGE-11",VehicleType.MOTO,"H1",SERVICE_FROM,null)));
        var ended=successful(svc.endMembership(new VehicleEndRequest(UUID.randomUUID(),first.identity().vehicleId(),first.identity().vehicleVersion(),first.identity().identityRevisionId(),first.membershipRevision().membershipRevisionId(),SERVICE_END)));
        var reused=successful(svc.register(new VehicleRegisterRequest(UUID.randomUUID(),"EDGE11",VehicleType.CAR,"H2",SERVICE_END,null)));
        assertEquals(ended.identity().vehicleVersion()+1,reused.identity().vehicleVersion());assertEquals(SERVICE_END,reused.membershipRevision().validFrom());assertEquals(SERVICE_END,reused.typeRevision().validFrom());
        try(Connection c=open()) {
            for(String table:List.of("vehicle_type_revisions","vehicle_membership_revisions")) {
                try(Statement st=c.createStatement();ResultSet rr=st.executeQuery("SELECT valid_to FROM "+table+" WHERE superseded_at IS NULL AND valid_from < '2030-02-01'")) {
                    assertTrue(rr.next());assertEquals(SERVICE_END,rr.getTimestamp(1).toInstant(),table+" closure");assertFalse(rr.next());
                }
            }
        }
    }
    private static void await(CountDownLatch latch) {
        try{if(!latch.await(10,TimeUnit.SECONDS))throw new AssertionError("barrier timeout");}
        catch(InterruptedException e){Thread.currentThread().interrupt();throw new AssertionError(e);}
    }
    private static void awaitFenceWait() throws SQLException {
        long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(4);
        try(Connection c=open()) {
            do {
                if(number(c,"SELECT COUNT(*) FROM performance_schema.data_lock_waits w JOIN performance_schema.data_locks l "
                        +"ON l.ENGINE_LOCK_ID=w.REQUESTING_ENGINE_LOCK_ID WHERE l.OBJECT_SCHEMA=DATABASE() AND l.OBJECT_NAME='billing_vehicle_fence'")>0)return;
            } while(System.nanoTime()<deadline);
        }
        fail("Expected real database fence lock wait was not observed");
    }
}
