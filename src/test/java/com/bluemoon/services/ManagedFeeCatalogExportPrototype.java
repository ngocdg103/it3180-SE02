package com.bluemoon.services;

import com.bluemoon.dao.*;
import com.bluemoon.models.*;
import com.bluemoon.models.FeeCatalog.*;
import com.bluemoon.views.FeeCatalogGateway.*;
import java.sql.*;
import java.time.Clock;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/** Lead-authorized executable prototype ONLY. No production schema, UI binding or filesystem output. */
final class ManagedFeeCatalogExportPrototype implements AutoCloseable {
    @FunctionalInterface interface Connections {Connection open() throws SQLException;}
    @FunctionalInterface interface Faults {void at(Point point) throws Exception;}
    enum Point {AFTER_STARTED,AFTER_ARTIFACT,AFTER_SUCCESS,BEFORE_COMMIT,AFTER_COMMIT,BEFORE_DOWNLOAD_RETURN}
    record Request(UUID requestId,UUID previewToken,List<String> codes,Metadata metadata){
        Request {Objects.requireNonNull(requestId);Objects.requireNonNull(previewToken);Objects.requireNonNull(metadata);codes=List.copyOf(codes);if(codes.isEmpty())throw new IllegalArgumentException();}
    }
    record Receipt(UUID requestId,int rowCount,int byteCount,String sha256) { }
    record Download(Receipt receipt,byte[] bytes){Download{bytes=bytes.clone();}public byte[] bytes(){return bytes.clone();}}
    private static final String PROCESS=UUID.randomUUID().toString();
    private final Connections connections;
    private final FeeCatalogRepository repository;
    private final Faults faults;
    private final int maxBytes;
    private final Account actor=SessionContext.getCurrentUser().orElse(null);
    private final long session=SessionContext.sessionIdFor(actor);
    private final String sessionKey=PROCESS+":"+session;
    private final Map<UUID,Snapshot> previews=new ConcurrentHashMap<>();
    private final AutoCloseable listener;
    private volatile boolean closed;
    private long generation;
    ManagedFeeCatalogExportPrototype(Connections connections,FeeCatalogRepository repository,int maxBytes,Faults faults){
        if(maxBytes<=0||maxBytes>16_000_000)throw new IllegalArgumentException("Prototype byte bound");
        this.connections=connections;this.repository=repository;this.maxBytes=maxBytes;this.faults=faults;
        listener=SessionContext.addListener(a->{if(!allowed())previews.clear();});
    }
    private boolean allowed(){return !closed&&SessionContext.currentAccountForSession(session).map(a->a.role()==Role.ADMIN||a.role()==Role.ACCOUNTANT).orElse(false);}
    private void require() throws SQLException {if(!allowed())throw new SQLException("Session revoked");}
    Result<Preview> preview(Filter filter){
        if(!allowed())return Result.failure(Outcome.DENIED);
        if(javafx.application.Platform.isFxApplicationThread())return Result.failure(Outcome.SYSTEM_ERROR);
        if(filter==null)return Result.failure(Outcome.VALIDATION_ERROR);
        long g;synchronized(SessionContext.class){g=++generation;previews.clear();}
        try{var snapshot=repository.preview(filter);synchronized(SessionContext.class){require();if(g!=generation)return Result.failure(Outcome.STALE_PREVIEW);var id=UUID.randomUUID();previews.put(id,snapshot);return Result.success(new Preview(id,snapshot));}}
        catch(Exception e){return Result.failure(allowed()?Outcome.SYSTEM_ERROR:Outcome.DENIED);}
    }
    Result<Receipt> export(Request request){
        if(!allowed())return Result.failure(Outcome.DENIED);
        if(javafx.application.Platform.isFxApplicationThread())return Result.failure(Outcome.SYSTEM_ERROR);
        if(request==null)return Result.failure(Outcome.VALIDATION_ERROR);
        Snapshot snapshot=previews.get(request.previewToken());if(snapshot==null)return Result.failure(Outcome.STALE_PREVIEW);
        final byte[] bytes;final List<Row> rows;final String fingerprint;
        try{
            snapshot.select(request.codes());require();rows=repository.selectedIfUnchanged(snapshot,request.codes());
            bytes=FeeCatalogCsv.serialize(rows);if(bytes.length>maxBytes)return Result.failure(Outcome.VALIDATION_ERROR);
            fingerprint=CatalogExportJournal.hash((snapshot.filter().toString()+new TreeSet<>(request.codes())+CatalogExportJournal.hash(bytes)).getBytes(java.nio.charset.StandardCharsets.UTF_8));
        }catch(FeeCatalogRepository.StaleCatalogException e){previews.remove(request.previewToken());return Result.failure(Outcome.STALE_PREVIEW);}
        catch(SelectionNotFoundException e){previews.remove(request.previewToken());return Result.failure(Outcome.NOT_FOUND);}
        catch(IllegalArgumentException e){return Result.failure(Outcome.VALIDATION_ERROR);}
        catch(Exception e){return Result.failure(allowed()?Outcome.SYSTEM_ERROR:Outcome.DENIED);}
        boolean commitAttempted=false,committed=false;
        try(var c=connections.open()){
            c.setTransactionIsolation(Connection.TRANSACTION_READ_COMMITTED);c.setAutoCommit(true);
            lock(c,request.requestId());
            try{
                require();
                try(var q=c.prepareStatement("SELECT fingerprint FROM fee_catalog_export_prototype WHERE request_id=?")){
                    q.setString(1,request.requestId().toString());try(var found=q.executeQuery()){
                        if(found.next()){
                            if(!fingerprint.equals(found.getString(1)))return Result.failure(Outcome.VALIDATION_ERROR);
                            var receipt=read(c,request.requestId(),false);synchronized(SessionContext.class){require();return receipt==null?Result.failure(Outcome.DENIED):Result.success(receipt.receipt());}
                        }
                    }
                }
                // Never adopt an unfinished/failed request id as a fresh attempt after restart.
                if(hasOutcome(c,request.requestId(),AuditOutcome.FAILED))return Result.failure(Outcome.VALIDATION_ERROR);
                if(hasOutcome(c,request.requestId(),AuditOutcome.STARTED))return Result.failure(Outcome.SYSTEM_ERROR);
                // A durable intent contains no CSV/metadata/path. The later artifact+SUCCESS share one tx.
                if(!hasOutcome(c,request.requestId(),AuditOutcome.STARTED))append(c,request.requestId(),rows.size(),AuditOutcome.STARTED);
                faults.at(Point.AFTER_STARTED);require();
                c.setAutoCommit(false);
                try(var q=c.prepareStatement("INSERT INTO fee_catalog_export_prototype(request_id,actor_user_id,session_key,state,row_count,byte_count,digest,fingerprint,csv_bytes) VALUES(?,?,?,'COMMITTED',?,?,?,?,?)")){
                    q.setString(1,request.requestId().toString());q.setLong(2,actor.userId());q.setString(3,sessionKey);q.setInt(4,rows.size());q.setInt(5,bytes.length);q.setString(6,CatalogExportJournal.hash(bytes));q.setString(7,fingerprint);q.setBytes(8,bytes);q.executeUpdate();
                }
                faults.at(Point.AFTER_ARTIFACT);append(c,request.requestId(),rows.size(),AuditOutcome.SUCCESS);faults.at(Point.AFTER_SUCCESS);
                // No artifact/SUCCESS is visible to read-committed gateways before this common boundary.
                synchronized(SessionContext.class){require();if(!previews.containsKey(request.previewToken()))throw new SQLException("Preview revoked");faults.at(Point.BEFORE_COMMIT);require();commitAttempted=true;c.commit();committed=true;}
                faults.at(Point.AFTER_COMMIT);
                synchronized(SessionContext.class){require();return Result.success(new Receipt(request.requestId(),rows.size(),bytes.length,CatalogExportJournal.hash(bytes)));}
            }catch(Exception failure){
                if(!commitAttempted){
                    try{c.rollback();c.setAutoCommit(true);if(!hasOutcome(c,request.requestId(),AuditOutcome.FAILED))append(c,request.requestId(),rows.size(),AuditOutcome.FAILED);}catch(Exception unknown){/* No public bytes; no invented terminal claim. */}
                }
                // After any commit attempt, including a lost reply, never claim rollback or return SUCCESS.
                return Result.failure(!allowed()&&!commitAttempted?Outcome.DENIED:Outcome.SYSTEM_ERROR);
            }finally{if(!committed)try{c.rollback();}catch(SQLException ignored){}unlock(c,request.requestId());previews.remove(request.previewToken());}
        }catch(Exception failure){return Result.failure(Outcome.SYSTEM_ERROR);}
    }
    Result<Receipt> resolve(UUID id){var r=load(id,false);return r.outcome()==Outcome.SUCCESS?Result.success(r.data().receipt()):Result.failure(r.outcome());}
    Result<Download> download(UUID id){return load(id,true);}
    private Result<Download> load(UUID id,boolean includeBytes){
        if(!allowed())return Result.failure(Outcome.DENIED);
        if(javafx.application.Platform.isFxApplicationThread())return Result.failure(Outcome.SYSTEM_ERROR);
        if(id==null)return Result.failure(Outcome.VALIDATION_ERROR);
        try(var c=connections.open()){
            c.setTransactionIsolation(Connection.TRANSACTION_READ_COMMITTED);c.setAutoCommit(true);lock(c,id);
            try{
                var data=read(c,id,includeBytes);if(includeBytes)faults.at(Point.BEFORE_DOWNLOAD_RETURN);
                boolean unresolved=false;
                if(data==null&&!includeBytes)try(var q=c.prepareStatement("SELECT 1 FROM audit_logs WHERE object_id=? AND action='FEE_CATALOG_EXPORT' AND actor_user_id=? AND outcome='STARTED' AND NOT EXISTS(SELECT 1 FROM audit_logs f WHERE f.object_id=? AND f.action='FEE_CATALOG_EXPORT' AND f.outcome='FAILED') LIMIT 1")){
                    q.setString(1,id.toString());q.setLong(2,actor.userId());q.setString(3,id.toString());try(var rows=q.executeQuery()){unresolved=rows.next();}
                }
                synchronized(SessionContext.class){require();return data==null?Result.failure(unresolved?Outcome.SYSTEM_ERROR:Outcome.NOT_FOUND):Result.success(data);}
            }
            finally{unlock(c,id);}
        }catch(Exception e){return Result.failure(allowed()?Outcome.SYSTEM_ERROR:Outcome.DENIED);}
    }
    private Download read(Connection c,UUID id,boolean includeBytes) throws SQLException {
        // UUID linkage is exact bytes, independent of schema/table text collation.
        // audit_logs declares utf8mb4 explicitly; this TEST artifact table inherits
        // the schema collation, which can differ (1267 on both MySQL 8.0 and 8.4).
        try(var q=c.prepareStatement("SELECT row_count,byte_count,digest,"+(includeBytes?"csv_bytes":"NULL")+" FROM fee_catalog_export_prototype e WHERE request_id=? AND actor_user_id=? AND session_key=? AND state='COMMITTED' AND EXISTS(SELECT 1 FROM audit_logs a WHERE a.action='FEE_CATALOG_EXPORT' AND CAST(a.object_id AS BINARY)=CAST(e.request_id AS BINARY) AND a.actor_user_id=e.actor_user_id AND a.outcome='SUCCESS')")){
            q.setString(1,id.toString());q.setLong(2,actor.userId());q.setString(3,sessionKey);
            try(var rows=q.executeQuery()){
                if(!rows.next())return null;var receipt=new Receipt(id,rows.getInt(1),rows.getInt(2),rows.getString(3));
                byte[] bytes=includeBytes?rows.getBytes(4):new byte[0];
                if(receipt.byteCount()>maxBytes||includeBytes&&(bytes.length!=receipt.byteCount()||!CatalogExportJournal.hash(bytes).equals(receipt.sha256())))throw new SQLException("Artifact integrity failure");
                return new Download(receipt,bytes);
            }
        }
    }
    private static void lock(Connection c,UUID id) throws SQLException {try(var q=c.prepareStatement("SELECT GET_LOCK(?,2)")){q.setString(1,"bm-managed-"+id);try(var rows=q.executeQuery()){if(!rows.next()||rows.getInt(1)!=1)throw new SQLException("Request unresolved/in progress");}}}
    private static void unlock(Connection c,UUID id){try(var q=c.prepareStatement("SELECT RELEASE_LOCK(?)")){q.setString(1,"bm-managed-"+id);q.execute();}catch(SQLException ignored){}}
    private static boolean hasOutcome(Connection c,UUID id,AuditOutcome outcome) throws SQLException {try(var q=c.prepareStatement("SELECT 1 FROM audit_logs WHERE action='FEE_CATALOG_EXPORT' AND object_id=? AND outcome=? LIMIT 1")){q.setString(1,id.toString());q.setString(2,outcome.name());try(var rows=q.executeQuery()){return rows.next();}}}
    private void append(Connection c,UUID id,int count,AuditOutcome outcome) throws SQLException {
        String phase=outcome==AuditOutcome.SUCCESS?"COMMITTED":outcome==AuditOutcome.STARTED?"INTENT":"ROLLED_BACK";
        AuditLogDAO.insert(c,new AuditEntry(0,Clock.systemUTC().instant(),actor.userId(),actor.username(),actor.role(),AuditAction.FEE_CATALOG_EXPORT,id.toString(),outcome,null,"{\"request_id\":\""+id+"\",\"row_count\":\""+count+"\",\"phase\":\""+phase+"\"}"));
    }
    @Override public void close(){synchronized(SessionContext.class){closed=true;previews.clear();}try{listener.close();}catch(Exception ignored){}}
}
