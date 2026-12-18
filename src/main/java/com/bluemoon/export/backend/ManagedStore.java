package com.bluemoon.export.backend;

import com.bluemoon.export.*;
import static com.bluemoon.export.ExportContract.Outcome.*;
import static com.bluemoon.export.ExportContract.*;
import com.bluemoon.export.ExportContract.*;
import java.sql.*;
import java.io.*;
import java.util.*;
import java.security.*;

/** Persistent coordination and immutable 64KiB chunks. No public filesystem paths. */
public final class ManagedStore {
    public enum Point {AFTER_INTENT,AFTER_BEGIN,AFTER_ARTIFACT,AFTER_SUCCESS,BEFORE_COMMIT,AFTER_COMMIT,BEFORE_CHUNK}
    @FunctionalInterface public interface Faults {void at(Point point)throws Exception;}
    @FunctionalInterface public interface Payload {void write(OutputStream out)throws Exception;}
    private final ExportDatabase.Connections runtime,worker;
    final ExportAuth auth;
    final String epoch;
    final Faults faults;
    public ManagedStore(ExportDatabase.Connections runtime,ExportDatabase.Connections worker,ExportAuth auth,String epoch){this(runtime,worker,auth,epoch,p->{});}
    public ManagedStore(ExportDatabase.Connections runtime,ExportDatabase.Connections worker,ExportAuth auth,String epoch,Faults faults){this.runtime=runtime;this.worker=worker;this.auth=auth;this.epoch=epoch;this.faults=faults;}
    public Connection open()throws SQLException {var c=runtime.open();c.setTransactionIsolation(Connection.TRANSACTION_READ_COMMITTED);return c;}
    static void quotaLock(Connection c)throws SQLException {try(var q=c.createStatement();var r=q.executeQuery("SELECT id FROM capacity WHERE id=1 FOR UPDATE")){if(!r.next())throw new SQLException("Provisioning required");}}
    public static boolean requestLock(Connection c,String id)throws SQLException {
        uuid(id);try(var q=c.prepareStatement("SELECT GET_LOCK(?,0)")){q.setString(1,"bm-export-request:"+id);try(var r=q.executeQuery()){return r.next()&&r.getInt(1)==1;}}
    }
    public static void uuid(String id){if(id==null||!UUID.fromString(id).toString().equals(id))throw new IllegalArgumentException("UUID");}
    public record Entry(String id,long actor,String login,String fingerprint,String state,int bytes,int rows,String digest,String epoch,String expires) {
        public Map<String,String> metadata(){return Map.of("id",id,"state",state,"bytes",Integer.toString(bytes),"rows",Integer.toString(rows),"digest",digest,"expires",expires==null?"":expires);}
    }
    public Entry entry(Connection c,String id,boolean lock)throws SQLException {
        try(var q=c.prepareStatement("SELECT id,actor,login_id,fingerprint,state,byte_count,row_count,digest,epoch,CAST(expires AS CHAR) FROM requests WHERE id=?"+(lock?" FOR UPDATE":""))){q.setString(1,id);try(var r=q.executeQuery()){return r.next()?new Entry(r.getString(1),r.getLong(2),r.getString(3),r.getString(4),r.getString(5),r.getInt(6),r.getInt(7),r.getString(8),r.getString(9),r.getString(10)):null;}}
    }
    public static void audit(Connection c,String id,long actor,String action,String outcome,String phase,int rows,String digest)throws SQLException {
        try(var q=c.prepareStatement("INSERT INTO audit_logs(request_id,actor,action,outcome,phase,row_count,digest) VALUES(?,?,?,?,?,?,?)")){
            q.setString(1,id);q.setLong(2,actor);q.setString(3,action);q.setString(4,outcome);q.setString(5,phase);q.setInt(6,rows);q.setString(7,digest);q.executeUpdate();
        }
    }
    /** Caller holds MySQL named request lock on this same connection through the common commit. */
    public Entry admit(Connection c,String token,String id,String fingerprint)throws Exception {
        boolean attempted=false,ended=false;
        c.setAutoCommit(false);
        try{
            var user=auth.require(c,token,true);quotaLock(c);var old=entry(c,id,true);
            if(old!=null){if(old.actor()!=user.actor()||!old.login().equals(user.login()))throw new Rejected(DENIED);if(!old.fingerprint().equals(fingerprint))throw new Rejected(CONFLICT);attempted=true;c.commit();ended=true;return old;}
            try(var q=c.prepareStatement("SELECT COUNT(*),COALESCE(SUM(actor=?),0) FROM requests WHERE state IN ('INTENT','RESERVED')")){
                q.setLong(1,user.actor());try(var r=q.executeQuery()){r.next();if(r.getInt(1)>=8||r.getInt(2)>=1)throw new Rejected(BUSY);}
            }
            try(var q=c.prepareStatement("INSERT INTO requests(id,actor,login_id,fingerprint,state,epoch) VALUES(?,?,?,?,'INTENT',?)")){
                q.setString(1,id);q.setLong(2,user.actor());q.setString(3,user.login());q.setString(4,fingerprint);q.setString(5,epoch);q.executeUpdate();
            }
            audit(c,id,user.actor(),"FEE_CATALOG_EXPORT","STARTED","INTENT",0,"");attempted=true;c.commit();ended=true;return null;
        }catch(Exception e){if(attempted)throw new Rejected(UNKNOWN);try{c.rollback();ended=true;}catch(SQLException unresolved){throw new Rejected(UNKNOWN);}throw e;}finally{if(ended)try{c.setAutoCommit(true);}catch(SQLException ignored){}}
    }
    public void reserve(Connection c,String token,String id,ExportCsv.Count count,int rows)throws Exception {
        if(count.bytes()<1||count.bytes()>MAX_BYTES||rows<1||rows>MAX_ROWS)throw new Rejected(CAPACITY);
        boolean attempted=false,ended=false;
        c.setAutoCommit(false);
        try{
            var user=auth.require(c,token,true);quotaLock(c);var e=entry(c,id,true);
            if(e==null||!e.state().equals("INTENT")||e.actor()!=user.actor()||!e.login().equals(user.login()))throw new Rejected(CONFLICT);
            try(var q=c.prepareStatement("SELECT COALESCE(SUM(byte_count),0),COALESCE(SUM(IF(actor=?,byte_count,0)),0) FROM requests WHERE state IN ('INTENT','RESERVED','COMMITTED')")){
                q.setLong(1,user.actor());try(var r=q.executeQuery()){r.next();if(r.getLong(1)+count.bytes()>256L*1024*1024||r.getLong(2)+count.bytes()>16L*1024*1024)throw new Rejected(CAPACITY);}
            }
            try(var q=c.prepareStatement("UPDATE requests SET state='RESERVED',byte_count=?,row_count=?,digest=? WHERE id=?")){q.setInt(1,count.bytes());q.setInt(2,rows);q.setString(3,count.digest());q.setString(4,id);q.executeUpdate();}
            attempted=true;c.commit();ended=true;
        }catch(Exception e){if(attempted)throw new Rejected(UNKNOWN);try{c.rollback();ended=true;}catch(SQLException unresolved){throw new Rejected(UNKNOWN);}throw e;}finally{if(ended)try{c.setAutoCommit(true);}catch(SQLException ignored){}}
    }
    public void commit(Connection c,String token,String id,Payload payload,Checked guard)throws Exception {
        boolean attempted=false,ended=false;
        c.setAutoCommit(false);
        try{
            var user=auth.require(c,token,true);var e=entry(c,id,true);
            if(e==null||!e.state().equals("RESERVED")||e.actor()!=user.actor()||!e.login().equals(user.login())||!e.epoch().equals(epoch))throw new Rejected(CONFLICT);
            faults.at(Point.AFTER_BEGIN);
            var sink=new ChunkSink(c,id);payload.write(sink);sink.finish();
            if(sink.total!=e.bytes()||!sink.digest().equals(e.digest()))throw new Rejected(CONFLICT);
            faults.at(Point.AFTER_ARTIFACT);
            audit(c,id,user.actor(),"FEE_CATALOG_EXPORT","SUCCESS","COMMITTED",e.rows(),e.digest());faults.at(Point.AFTER_SUCCESS);
            guard.check();auth.require(c,token,true);faults.at(Point.BEFORE_COMMIT);
            // Recheck after the test checkpoint as well; hooks cannot bypass revocation.
            try(var authority=auth.guard(c,token)){
                try(var q=c.prepareStatement("UPDATE requests SET state='COMMITTED',committed=UTC_TIMESTAMP(6),expires=UTC_TIMESTAMP(6)+INTERVAL 24 HOUR WHERE id=?")){q.setString(1,id);q.executeUpdate();}
                attempted=true;c.commit();ended=true;
            }
            faults.at(Point.AFTER_COMMIT);
        }catch(Exception e){
            if(attempted)throw new Rejected(UNKNOWN);
            try{c.rollback();ended=true;}catch(SQLException unknown){throw new Rejected(UNKNOWN);}
            throw e;
        }finally{if(ended)try{c.setAutoCommit(true);}catch(SQLException ignored){}}
    }
    @FunctionalInterface public interface Checked{void check()throws Exception;}
    private static final class ChunkSink extends OutputStream {
        final Connection c;final String id;final byte[] buffer=new byte[CHUNK];final MessageDigest hash=ExportCsv.sha();int used,total,sequence;String digest;
        ChunkSink(Connection c,String id){this.c=c;this.id=id;}
        public void write(int b)throws IOException{byte[] one={(byte)b};write(one,0,1);}
        public void write(byte[] b,int off,int n)throws IOException {
            Objects.checkFromIndexSize(off,n,b.length);if(n>MAX_BYTES-total)throw new IOException("Payload limit");hash.update(b,off,n);total+=n;
            while(n>0){int part=Math.min(n,CHUNK-used);System.arraycopy(b,off,buffer,used,part);used+=part;off+=part;n-=part;if(used==CHUNK)flushChunk();}
        }
        void flushChunk()throws IOException {
            if(used==0)return;try(var q=c.prepareStatement("INSERT INTO chunks VALUES(?,?,?)")){q.setString(1,id);q.setInt(2,sequence++);q.setBinaryStream(3,new ByteArrayInputStream(buffer,0,used),used);q.executeUpdate();used=0;}catch(SQLException e){throw new IOException("Payload unavailable",e);}
        }
        void finish()throws IOException{flushChunk();digest=HexFormat.of().formatHex(hash.digest());}
        String digest(){return digest;}
    }
    /** Only called with the request lock held and a proven successful rollback/read of terminal DB truth. */
    public void fail(Connection c,String id)throws SQLException {
        c.setAutoCommit(false);
        try{quotaLock(c);var e=entry(c,id,true);if(e!=null&&(e.state().equals("INTENT")||e.state().equals("RESERVED"))){
            try(var q=c.prepareStatement("UPDATE requests SET state='FAILED' WHERE id=?")){q.setString(1,id);q.executeUpdate();}
            audit(c,id,e.actor(),"FEE_CATALOG_EXPORT","FAILED","ROLLED_BACK",e.rows(),"");
        }c.commit();}catch(SQLException e){c.rollback();throw e;}finally{c.setAutoCommit(true);}
    }
    public Entry resolve(String token,String id,String fingerprint)throws Exception {
        uuid(id);try(var c=open()){
            var user=auth.require(c,token,false);
            if(!requestLock(c,id))throw new Rejected(UNKNOWN);
            var e=entry(c,id,false);
            if(e==null){
                if(fingerprint==null)throw new Rejected(NOT_FOUND);
                // Lock proves no writer; tombstone fences any delayed/queued create before reporting terminal.
                c.setAutoCommit(false);quotaLock(c);
                try(var q=c.prepareStatement("INSERT INTO requests(id,actor,login_id,fingerprint,state,epoch) VALUES(?,?,?,?,'FAILED',?)")){
                    q.setString(1,id);q.setLong(2,user.actor());q.setString(3,user.login());q.setString(4,fingerprint);q.setString(5,epoch);q.executeUpdate();
                }
                audit(c,id,user.actor(),"FEE_CATALOG_EXPORT","FAILED","FENCED_NO_COMMIT",0,"");c.commit();e=entry(c,id,false);
            }
            if(e.actor()!=user.actor()&&user.role()!=com.bluemoon.models.Role.ADMIN)throw new Rejected(NOT_FOUND);
            if(fingerprint!=null&&!fingerprint.isBlank()&&!e.fingerprint().equals(fingerprint))throw new Rejected(CONFLICT);
            if(e.state().equals("INTENT")||e.state().equals("RESERVED")){
                // Obtaining this connection-scoped lock proves the previous writer connection ended.
                fail(c,id);e=entry(c,id,false);
            }
            if(e.state().equals("COMMITTED")){
                verifyCommitted(c,e);
                try(var q=c.prepareStatement("SELECT expires<=UTC_TIMESTAMP(6) FROM requests WHERE id=?")){q.setString(1,id);try(var r=q.executeQuery()){r.next();if(r.getBoolean(1))e=new Entry(e.id(),e.actor(),e.login(),e.fingerprint(),"EXPIRED",e.bytes(),e.rows(),e.digest(),e.epoch(),e.expires());}}
            }
            auth.require(c,token,false);return e;
        }
    }
    void verifyCommitted(Connection c,Entry e)throws Exception {
        try(var q=c.prepareStatement("SELECT 1 FROM audit_logs WHERE CAST(request_id AS BINARY)=CAST(? AS BINARY) AND actor=? AND action='FEE_CATALOG_EXPORT' AND outcome='SUCCESS' AND digest=?")){
            q.setString(1,e.id());q.setLong(2,e.actor());q.setString(3,e.digest());try(var r=q.executeQuery()){if(!r.next())throw new Rejected(UNKNOWN);}
        }
        var digest=ExportCsv.sha();int total=0;
        for(int seq=0;;seq++){byte[] b=chunk(c,e.id(),seq);if(b==null)break;if(total>MAX_BYTES-b.length)throw new Rejected(UNKNOWN);digest.update(b);total+=b.length;}
        if(total!=e.bytes()||!HexFormat.of().formatHex(digest.digest()).equals(e.digest()))throw new Rejected(UNKNOWN);
    }
    private Entry downloadable(Connection c,String token,String id,boolean lock)throws Exception {
        var user=auth.require(c,token,lock);Entry e=entry(c,id,false);
        if(e==null||e.actor()!=user.actor()||!e.login().equals(user.login()))throw new Rejected(NOT_FOUND);
        try(var q=c.prepareStatement("SELECT 1 FROM requests e WHERE e.id=? AND e.state='COMMITTED' AND e.expires>UTC_TIMESTAMP(6) AND EXISTS(SELECT 1 FROM audit_logs a WHERE CAST(a.request_id AS BINARY)=CAST(e.id AS BINARY) AND a.actor=e.actor AND a.action='FEE_CATALOG_EXPORT' AND a.outcome='SUCCESS' AND a.digest=e.digest)"+(lock?" FOR SHARE":""))){q.setString(1,id);try(var r=q.executeQuery()){if(!r.next())throw new Rejected(EXPIRED);}}
        return e;
    }
    private byte[] chunk(Connection c,String id,int sequence)throws SQLException {
        try(var q=c.prepareStatement("SELECT payload,OCTET_LENGTH(payload) FROM chunks WHERE request_id=? AND sequence_no=?")){
            q.setString(1,id);q.setInt(2,sequence);try(var r=q.executeQuery()){if(!r.next())return null;int n=r.getInt(2);if(n<1||n>CHUNK)throw new SQLException("Integrity");return r.getBytes(1);}
        }
    }
    public record Transfer(String lease,Entry entry){}
    public Transfer beginDownload(String token,String id)throws Exception {
        uuid(id);try(var c=open()){
            c.setAutoCommit(false);var e=downloadable(c,token,id,true);
            var hash=ExportCsv.sha();int total=0,seq=0;
            while(true){byte[] b=chunk(c,id,seq++);if(b==null)break;if(total>MAX_BYTES-b.length)throw new Rejected(SYSTEM_ERROR);hash.update(b);total+=b.length;}
            if(total!=e.bytes()||!HexFormat.of().formatHex(hash.digest()).equals(e.digest()))throw new Rejected(SYSTEM_ERROR);
            String lease=UUID.randomUUID().toString();try(var q=c.prepareStatement("INSERT INTO download_leases VALUES(?,?,UTC_TIMESTAMP(6)+INTERVAL 1 MINUTE)")){q.setString(1,lease);q.setString(2,id);q.executeUpdate();}
            transferAudit(c,lease,e,"STARTED","DOWNLOAD_STARTED");auth.require(c,token,true);c.commit();return new Transfer(lease,e);
        }
    }
    public void stream(String token,Transfer transfer,OutputStream out)throws Exception {
        var expected=transfer.entry();int total=0;
        try(var c=open()){
            for(int seq=0;total<expected.bytes();seq++){
                c.setAutoCommit(false);
                faults.at(Point.BEFORE_CHUNK);
                try(var authority=auth.guard(c,token)){
                    var e=downloadable(c,token,expected.id(),true);byte[] b=chunk(c,e.id(),seq);if(b==null||b.length>e.bytes()-total)throw new Rejected(SYSTEM_ERROR);
                    try(var q=c.prepareStatement("UPDATE download_leases SET expires=UTC_TIMESTAMP(6)+INTERVAL 1 MINUTE WHERE id=?")){q.setString(1,transfer.lease());if(q.executeUpdate()!=1)throw new Rejected(EXPIRED);}
                    auth.require(c,token,true);
                    out.write(b);out.flush();total+=b.length;c.commit();
                }catch(Exception failure){c.rollback();throw failure;}finally{c.setAutoCommit(true);}
            }
        }
    }
    public void finishDownload(Transfer t,boolean responseCompleted)throws Exception {
        try(var c=open()){
            c.setAutoCommit(false);
            transferAudit(c,t.lease(),t.entry(),responseCompleted?"SUCCESS":"UNKNOWN",responseCompleted?"DOWNLOAD_RESPONSE_COMPLETED":"DOWNLOAD_UNKNOWN");
            try(var q=c.prepareStatement("DELETE FROM download_leases WHERE id=?")){q.setString(1,t.lease());q.executeUpdate();}c.commit();
        }
    }
    private static void transferAudit(Connection c,String lease,Entry e,String outcome,String phase)throws SQLException {
        try(var q=c.prepareStatement("INSERT INTO audit_logs(request_id,actor,action,outcome,phase,row_count,operation_id) VALUES(?,?,'FEE_CATALOG_DOWNLOAD',?,?,?,?)")){
            q.setString(1,e.id());q.setLong(2,e.actor());q.setString(3,outcome);q.setString(4,phase);q.setInt(5,e.rows());q.setString(6,lease);q.executeUpdate();
        }
    }
    public boolean deliveryCompleted(String token,String id,String lease)throws Exception {
        uuid(id);uuid(lease);try(var c=open()){
            downloadable(c,token,id,false);
            try(var q=c.prepareStatement("SELECT 1 FROM audit_logs WHERE request_id=? AND operation_id=? AND phase='DOWNLOAD_RESPONSE_COMPLETED' AND outcome='SUCCESS'")){
                q.setString(1,id);q.setString(2,lease);try(var r=q.executeQuery()){return r.next();}
            }
        }
    }
    public void delete(String token,String id,boolean confirmed)throws Exception {
        if(!confirmed)throw new Rejected(VALIDATION_ERROR);uuid(id);
        try(var c=worker.open()){
            c.setAutoCommit(false);var user=auth.require(c,token,true);quotaLock(c);var e=entry(c,id,true);
            if(e==null||user.role()!=com.bluemoon.models.Role.ADMIN&&(user.actor()!=e.actor()||!user.login().equals(e.login())))throw new Rejected(NOT_FOUND);
            if(e.state().equals("INTENT")||e.state().equals("RESERVED"))throw new Rejected(UNKNOWN);
            if(e.state().equals("COMMITTED")){remove(c,e,"DELETED",user.actor());}c.commit();
        }
    }
    private static void remove(Connection c,Entry e,String state,long actor)throws SQLException {
        try(var q=c.prepareStatement("DELETE FROM chunks WHERE request_id=?")){q.setString(1,e.id());q.executeUpdate();}
        try(var q=c.prepareStatement("UPDATE requests SET state=? WHERE id=?")){q.setString(1,state);q.setString(2,e.id());q.executeUpdate();}
        audit(c,e.id(),actor,"FEE_CATALOG_DELETE","SUCCESS",state,e.rows(),"");
    }
    /** Small batches; scheduler belongs to server lifecycle, never JavaFX. Audit and UUID ledger are retained. */
    public void cleanup()throws Exception {
        try(var c=worker.open()){
            c.setAutoCommit(false);quotaLock(c);
            var ids=new ArrayList<String>();
            try(var q=c.createStatement();var r=q.executeQuery("SELECT r.id FROM requests r WHERE r.state='COMMITTED' AND r.expires<=UTC_TIMESTAMP(6) AND NOT EXISTS(SELECT 1 FROM download_leases d WHERE d.request_id=r.id AND d.expires>UTC_TIMESTAMP(6)) ORDER BY r.id LIMIT 32 FOR UPDATE")){while(r.next())ids.add(r.getString(1));}
            for(String id:ids)remove(c,entry(c,id,false),"EXPIRED",0);
            try(var q=c.createStatement()){q.executeUpdate("DELETE FROM download_leases WHERE expires<=UTC_TIMESTAMP(6)");q.executeUpdate("DELETE FROM previews WHERE expires<=UTC_TIMESTAMP(6)");}
            c.commit();
        }
    }
    public void reconcileAbandoned()throws Exception {
        var ids=new ArrayList<String>();
        try(var c=worker.open();var q=c.createStatement();var r=q.executeQuery("SELECT id FROM requests WHERE state IN ('INTENT','RESERVED') ORDER BY created LIMIT 32")){while(r.next())ids.add(r.getString(1));}
        for(String id:ids)try(var c=worker.open()){
            c.setTransactionIsolation(Connection.TRANSACTION_READ_COMMITTED);
            if(requestLock(c,id))fail(c,id); // Transaction/lock holder must have ended; no age-based inference.
        }
    }
    public List<Map<String,String>> ownRequests(String token)throws Exception {
        try(var c=open()){
            var user=auth.require(c,token,false);var out=new ArrayList<Map<String,String>>();
            try(var q=c.prepareStatement("SELECT id FROM requests WHERE actor=? ORDER BY created DESC,id DESC LIMIT 100")){q.setLong(1,user.actor());try(var r=q.executeQuery()){while(r.next())out.add(entry(c,r.getString(1),false).metadata());}}
            return List.copyOf(out);
        }
    }
}
