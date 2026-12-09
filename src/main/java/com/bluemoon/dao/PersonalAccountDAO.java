package com.bluemoon.dao;

import com.bluemoon.config.DatabaseConnection;
import com.bluemoon.models.*;
import java.sql.*;
import java.util.*;

/** US-013 persistence only. Credential policy/session coordination belong to Dev-3 Service. */
public final class PersonalAccountDAO implements PersonalAccountRepository {
    private final DatabaseConnection connections;
    private final AuditTrail audit;
    public PersonalAccountDAO(DatabaseConnection connections, AuditTrail audit) {
        this.connections=Objects.requireNonNull(connections); this.audit=Objects.requireNonNull(audit);
    }
    private static void actor(long id) { if(id<=0) throw new IllegalArgumentException("Authenticated account required"); }
    private static PersonalAccountProfile profile(ResultSet r) throws SQLException {
        return new PersonalAccountProfile(new Account(r.getLong("id"),r.getString("username"),r.getString("ho_ten"),Role.valueOf(r.getString("role"))),r.getString("trang_thai"),r.getLong("version"));
    }
    @Override public Optional<PersonalAccountProfile> find(long actorId) throws SQLException {
        actor(actorId);
        try(var c=connections.getConnection();var s=c.prepareStatement("SELECT id,username,ho_ten,role,trang_thai,version FROM users WHERE id=?")) {
            s.setLong(1,actorId);try(var r=s.executeQuery()){return r.next()?Optional.of(profile(r)):Optional.empty();}
        }
    }
    @Override public <T> T inTransaction(long actorId,long expectedVersion,Work<T> work) throws SQLException {
        actor(actorId);Objects.requireNonNull(work);
        try(var c=connections.getConnection()) {
            c.setAutoCommit(false);
            try {
                LockedAccount stored;
                try(var s=c.prepareStatement("SELECT id,username,ho_ten,role,trang_thai,version,password_hash FROM users WHERE id=? FOR UPDATE")) {
                    s.setLong(1,actorId);try(var r=s.executeQuery()) {
                        if(!r.next())throw new Refused(Refused.Reason.MISSING);
                        stored=new LockedAccount(profile(r),r.getString("password_hash"));
                    }
                }
                if(!stored.profile().state().equals("ACTIVE"))throw new Refused(Refused.Reason.LOCKED);
                if(stored.profile().version()!=expectedVersion)throw new Refused(Refused.Reason.STALE);
                var writer=new TxWriter(c,stored);
                T result;
                try { result=work.apply(stored,writer); if(writer.failed)throw new SQLException("Writer failure requires rollback"); }
                finally { writer.closed=true; }
                c.commit();return result;
            } catch(SQLException|RuntimeException|Error failure) {
                try{c.rollback();}catch(SQLException rollback){failure.addSuppressed(rollback);}throw failure;
            }
        }
    }
    private final class TxWriter implements Writer {
        final Connection c; final LockedAccount stored;
        boolean used,failed,closed;
        TxWriter(Connection c,LockedAccount stored){this.c=c;this.stored=stored;}
        @Override public PersonalAccountProfile name(String name) throws SQLException {
            return write(name,null);
        }
        @Override public PersonalAccountProfile passwordHash(String hash) throws SQLException {
            return write(null,hash);
        }
        private PersonalAccountProfile write(String name,String hash) throws SQLException {
            try {
                if(closed||used)throw new SQLException("Writer is single use within its callback"); used=true;
                if(hash==null&&(name==null||name.isBlank()||name.codePointCount(0,name.length())>50))throw new SQLException("Invalid name");
                if(hash!=null&&!hash.matches("\\$2[aby]\\$12\\$[./A-Za-z0-9]{53}"))throw new SQLException("Expected cost-12 BCrypt hash");
                var before=stored.profile();
                try(var s=c.prepareStatement("UPDATE users SET "+(hash==null?"ho_ten":"password_hash")+"=? WHERE id=? AND version=? AND trang_thai='ACTIVE'")) {
                    s.setString(1,hash==null?name:hash);s.setLong(2,before.account().userId());s.setLong(3,before.version());
                    if(s.executeUpdate()!=1)throw new Refused(Refused.Reason.STALE);
                }
                audit.record(c,hash==null?AuditAction.ACCOUNT_PROFILE_UPDATE:AuditAction.ACCOUNT_PASSWORD_CHANGE,Long.toString(before.account().userId()),
                    hash==null?Map.of("ho_ten",before.account().hoTen()):Map.of(),hash==null?Map.of("ho_ten",name):Map.of());
                var a=before.account();
                return new PersonalAccountProfile(new Account(a.userId(),a.username(),hash==null?name:a.hoTen(),a.role()),before.state(),before.version()+1);
            } catch(SQLException|RuntimeException|Error failure) {failed=true;throw failure;}
        }
    }
}
