package com.bluemoon.services;

import com.bluemoon.config.DatabaseConnection;
import com.bluemoon.dao.AuditLogDAO;
import com.bluemoon.models.*;
import java.sql.*;
import java.time.Clock;
import java.util.*;

/** US-021-only idempotent append. Does not alter US-019 writers or reconciliation behavior. */
final class CatalogExportAudit implements FeeCatalogService.Audit {
    private final DatabaseConnection connections;
    private final Clock clock;
    CatalogExportAudit(DatabaseConnection connections,Clock clock){this.connections=connections;this.clock=clock;}
    @Override public Set<UUID> unfinished(Account viewer) throws SQLException {
        String query="SELECT DISTINCT s.object_id FROM audit_logs s WHERE s.action='FEE_CATALOG_EXPORT' AND s.outcome='STARTED' "
            +"AND (? OR s.actor_user_id=?) AND NOT EXISTS(SELECT 1 FROM audit_logs r WHERE r.action=s.action AND r.object_id=s.object_id AND r.outcome IN ('SUCCESS','FAILED'))";
        try(var c=connections.getConnection();var s=c.prepareStatement(query)){
            s.setBoolean(1,viewer.role()==Role.ADMIN);s.setLong(2,viewer.userId());var ids=new HashSet<UUID>();
            try(var r=s.executeQuery()){while(r.next()){try{ids.add(UUID.fromString(r.getString(1)));}catch(RuntimeException malformed){throw new SQLException("Invalid catalog audit request");}}}
            return Set.copyOf(ids);
        }
    }
    @Override public boolean hasStarted(CatalogExportJournal.Entry entry) throws SQLException {
        try(var c=connections.getConnection();var s=c.prepareStatement("SELECT 1 FROM audit_logs WHERE action='FEE_CATALOG_EXPORT' AND object_id=? AND outcome='STARTED' LIMIT 1")){
            s.setString(1,entry.id().toString());try(var r=s.executeQuery()){return r.next();}
        }
    }
    @Override public void append(CatalogExportJournal.Entry e,AuditOutcome outcome) throws SQLException {
        String lockName="bm-catalog-"+e.id();
        try(var c=connections.getConnection()){
            boolean locked=false;c.setAutoCommit(false);
            try{
                try(var s=c.prepareStatement("SELECT GET_LOCK(?,5)")){s.setString(1,lockName);try(var r=s.executeQuery()){locked=r.next()&&r.getInt(1)==1;}}
                if(!locked)throw new SQLException("Catalog audit request in use");
                try(var s=c.prepareStatement("SELECT 1 FROM audit_logs WHERE action='FEE_CATALOG_EXPORT' AND object_id=? AND outcome=? LIMIT 1")){
                    s.setString(1,e.id().toString());s.setString(2,outcome.name());
                    try(var r=s.executeQuery()){if(r.next()){c.rollback();return;}}
                }
                String json="{\"request_id\":\""+e.id()+"\",\"row_count\":\""+e.count()+"\",\"phase\":\""+(outcome==AuditOutcome.SUCCESS?"PUBLISHED":outcome==AuditOutcome.STARTED?"INTENT":"NOT_PUBLISHED")+"\"}";
                // Original captured actor, including during recovery; never impersonate a subsequent login.
                AuditLogDAO.insert(c,new AuditEntry(0,clock.instant(),e.actor().userId(),e.actor().username(),e.actor().role(),
                    AuditAction.FEE_CATALOG_EXPORT,e.id().toString(),outcome,null,json));
                c.commit();
            }catch(SQLException|RuntimeException failure){try{c.rollback();}catch(SQLException ex){failure.addSuppressed(ex);}throw failure;}
            finally{if(locked)try(var s=c.prepareStatement("SELECT RELEASE_LOCK(?)")){s.setString(1,lockName);s.execute();}}
        }
    }
}
