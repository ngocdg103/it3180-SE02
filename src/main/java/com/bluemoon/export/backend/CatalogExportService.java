package com.bluemoon.export.backend;

import com.bluemoon.export.*;
import com.bluemoon.export.ExportContract.*;
import static com.bluemoon.export.ExportContract.Outcome.*;
import com.bluemoon.models.FeeCatalog.*;
import com.bluemoon.dao.FeeCatalogRepository;
import java.sql.*;
import java.io.*;
import java.util.*;
import javax.crypto.*;
import javax.crypto.spec.*;

/** Server-side application boundary. Auth precedes source access; no trusted client identity inputs. */
public final class CatalogExportService {
    final ManagedStore store;
    final FeeCatalogRepository source;
    private final byte[] key;
    public CatalogExportService(ManagedStore store,FeeCatalogRepository source,byte[] key){if(key.length<32)throw new IllegalArgumentException("Fingerprint key");this.store=store;this.source=source;this.key=key.clone();}
    public static String requestFingerprint(Map<String,String> fields)throws IOException {
        var canonical=new TreeMap<>(fields);canonical.remove("fingerprint");return HexFormat.of().formatHex(ExportCsv.sha().digest(ExportWire.encode(canonical)));
    }
    private String fingerprint(String value)throws Exception {
        if(value==null||!value.matches("[0-9a-f]{64}"))throw new Rejected(VALIDATION_ERROR);
        var mac=Mac.getInstance("HmacSHA256");mac.init(new SecretKeySpec(key,"HmacSHA256"));return HexFormat.of().formatHex(mac.doFinal(value.getBytes(java.nio.charset.StandardCharsets.US_ASCII)));
    }
    public Reply preview(String token,Filter filter)throws Exception {
        try(var c=store.open()){
            var user=store.auth.require(c,token,false);
            final Snapshot snapshot;
            try{snapshot=source.preview(filter);}catch(SQLException e){if("54000".equals(e.getSQLState()))throw new Rejected(CAPACITY);throw e;}
            String preview=ExportAuth.token();String digest=ExportCsv.snapshotDigest(snapshot.rows());
            c.setAutoCommit(false);store.auth.require(c,token,true);
            try(var q=c.prepareStatement("INSERT INTO previews(login_id,token_hash,filter_date,kind,status,digest,expires) VALUES(?,?,?,?,?,?,UTC_TIMESTAMP(6)+INTERVAL 5 MINUTE) ON DUPLICATE KEY UPDATE token_hash=VALUES(token_hash),filter_date=VALUES(filter_date),kind=VALUES(kind),status=VALUES(status),digest=VALUES(digest),expires=VALUES(expires)")){
                q.setString(1,user.login());q.setString(2,ExportCsv.hash(preview));q.setObject(3,filter.date());q.setString(4,filter.kind()==null?"ALL":filter.kind().name());q.setString(5,filter.status()==null?"ALL":filter.status().name());q.setString(6,digest);q.executeUpdate();
            }c.commit();return Reply.ok(Map.of("preview",preview,"rows",ExportWire.rows(snapshot.rows())));
        }
    }
    private record Preview(Filter filter,String digest){}
    private Preview preview(Connection c,String token,String preview,boolean lock)throws Exception {
        var user=store.auth.require(c,token,lock);
        try(var q=c.prepareStatement("SELECT filter_date,kind,status,digest FROM previews WHERE login_id=? AND token_hash=? AND expires>UTC_TIMESTAMP(6)"+(lock?" FOR SHARE":""))){
            q.setString(1,user.login());q.setString(2,ExportCsv.hash(preview));try(var r=q.executeQuery()){if(!r.next())throw new Rejected(STALE_PREVIEW);return new Preview(Filter.parse(r.getObject(1,java.time.LocalDate.class),r.getString(2),r.getString(3)),r.getString(4));}
        }
    }
    public void invalidate(String token)throws Exception {try(var c=store.open()){
        var user=store.auth.require(c,token,false);try(var q=c.prepareStatement("DELETE FROM previews WHERE login_id=?")){q.setString(1,user.login());q.executeUpdate();}
    }}
    public Reply create(String token,Map<String,String> fields)throws Exception {
        if(!fields.keySet().equals(Set.of("id","preview","codes","recipient","purpose","fingerprint")))throw new Rejected(VALIDATION_ERROR);
        String id=fields.get("id");ManagedStore.uuid(id);
        new Metadata(fields.get("recipient"),fields.get("purpose"));
        String fp=fields.get("fingerprint");if(!requestFingerprint(fields).equals(fp))throw new Rejected(CONFLICT);
        String storedFingerprint=fingerprint(fp);var codes=List.of(fields.get("codes").split(",",-1));if(codes.size()>1000)throw new Rejected(CAPACITY);
        boolean admitted=false,unknown=false;
        try(var c=store.open()){
            store.auth.require(c,token,false);if(!ManagedStore.requestLock(c,id))throw new Rejected(UNKNOWN);
            try{
                var previous=store.admit(c,token,id,storedFingerprint);
                if(previous!=null){
                    if(previous.state().equals("COMMITTED")){store.verifyCommitted(c,previous);store.auth.require(c,token,false);return Reply.ok(previous.metadata());}
                    if(previous.state().equals("INTENT")||previous.state().equals("RESERVED")){store.fail(c,id);throw new Rejected(CONFLICT);}
                    throw new Rejected(CONFLICT);
                }
                admitted=true;store.faults.at(ManagedStore.Point.AFTER_INTENT);
                var preview=preview(c,token,fields.get("preview"),false);
                final Snapshot current;
                try{current=source.preview(preview.filter());}catch(SQLException e){if("54000".equals(e.getSQLState()))throw new Rejected(CAPACITY);throw e;}
                if(!ExportCsv.snapshotDigest(current.rows()).equals(preview.digest()))throw new Rejected(STALE_PREVIEW);
                var selected=current.select(codes); // immutable, bounded <=1000 validated rows; both passes use these same objects.
                var count=ExportCsv.write(selected,OutputStream.nullOutputStream());
                store.reserve(c,token,id,count,selected.size());
                store.commit(c,token,id,out->ExportCsv.write(selected,out),()->preview(c,token,fields.get("preview"),true));
                store.auth.require(c,token,false);return Reply.ok(store.entry(c,id,false).metadata());
            }catch(Exception e){
                unknown=e instanceof Rejected r&&r.outcome==UNKNOWN;
                if(admitted&&!unknown)try{store.fail(c,id);}catch(SQLException unresolved){throw new Rejected(UNKNOWN);}
                throw e;
            }
        }
    }
    public Reply resolve(String token,String id,String fp)throws Exception {return Reply.ok(store.resolve(token,id,fp==null||fp.isBlank()?null:fingerprint(fp)).metadata());}
}
