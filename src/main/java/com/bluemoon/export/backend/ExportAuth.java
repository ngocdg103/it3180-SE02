package com.bluemoon.export.backend;

import com.bluemoon.auth.ExportScopeBridge;
import com.bluemoon.auth.TrustedAuthWire;
import com.bluemoon.export.*;
import static com.bluemoon.export.ExportContract.Outcome.*;
import com.bluemoon.export.ExportContract.Rejected;
import com.bluemoon.models.*;
import java.sql.*;
import java.util.*;
import java.security.*;
import org.mindrot.jbcrypt.BCrypt;

/** Trusted backend authority; account and session mutation credentials are never used by JavaFX. */
public final class ExportAuth {
    public record Identity(long actor,String login,Role role,String username){}
    public record Login(String token,Account account){}
    private final ExportDatabase.Connections accounts,sessions,coreFence;
    private final String epoch;
    private static final SecureRandom RANDOM=new SecureRandom();
    private static final String DUMMY=BCrypt.hashpw(UUID.randomUUID().toString(),BCrypt.gensalt(10));
    public ExportAuth(ExportDatabase.Connections accounts,ExportDatabase.Connections sessions,String epoch){this(accounts,sessions,null,epoch);}
    public ExportAuth(ExportDatabase.Connections accounts,ExportDatabase.Connections sessions,ExportDatabase.Connections coreFence,String epoch){
        this.accounts=Objects.requireNonNull(accounts,"accounts");
        this.sessions=Objects.requireNonNull(sessions,"sessions");
        this.coreFence=coreFence;
        this.epoch=Objects.requireNonNull(epoch,"epoch");
        if(epoch.isBlank())throw new IllegalArgumentException("epoch must not be blank");
    }
    public String epoch(){return epoch;}
    public boolean hasCoreLoginFence(){return coreFence!=null;}
    public static String token(){byte[] b=new byte[32];RANDOM.nextBytes(b);return Base64.getUrlEncoder().withoutPadding().encodeToString(b);}
    public Login login(String username,String password)throws Exception {
        if(username==null||!username.matches("[A-Za-z0-9]{4,50}")||password==null||password.length()<6||password.length()>4096)throw new Rejected(VALIDATION_ERROR);
        Account account=null;String stamp=null;
        try(var c=accounts.open()){
            c.setAutoCommit(false);
            try(var q=c.prepareStatement("SELECT id,username,ho_ten,role,password_hash,trang_thai,so_lan_sai,locked_until,UTC_TIMESTAMP(6) FROM users WHERE username=? FOR UPDATE")){
                q.setString(1,username);try(var r=q.executeQuery()){
                    if(!r.next()){BCrypt.checkpw(password,DUMMY);throw new Rejected(DENIED);}
                    boolean locked=r.getString(6).equals("LOCKED")&&(r.getTimestamp(8)==null||r.getTimestamp(8).after(r.getTimestamp(9)));
                    if(locked)throw new Rejected(DENIED);
                    boolean correct=BCrypt.checkpw(password,r.getString(5));
                    int failures=r.getString(6).equals("LOCKED")?0:r.getInt(7);
                    try(var update=c.prepareStatement("UPDATE users SET so_lan_sai=?,trang_thai=?,locked_until=IF(?,UTC_TIMESTAMP(6)+INTERVAL 5 MINUTE,NULL) WHERE id=?")){
                        update.setInt(1,correct?0:failures+1);update.setString(2,!correct&&failures+1>=6?"LOCKED":"ACTIVE");update.setBoolean(3,!correct&&failures+1>=6);update.setLong(4,r.getLong(1));update.executeUpdate();
                    }
                    if(correct){account=new Account(r.getLong(1),r.getString(2),r.getString(3),Role.valueOf(r.getString(4)));stamp=ExportCsv.hash(r.getString(5));}
                }
            }
            c.commit();
        }
        if(account==null||account.role()==Role.RESIDENT)throw new Rejected(DENIED);
        String token=token(),login=UUID.randomUUID().toString();
        try(var c=sessions.open()){
            c.setTransactionIsolation(Connection.TRANSACTION_READ_COMMITTED);
            c.setAutoCommit(false);
            try(var q=c.prepareStatement("UPDATE sessions SET active=0 WHERE actor=? AND active=1")){q.setLong(1,account.userId());q.executeUpdate();}
            try(var q=c.prepareStatement("INSERT INTO sessions(token_hash,login_id,actor,role,credential_stamp,epoch,active,expires) VALUES(?,?,?,?,?,?,1,UTC_TIMESTAMP(6)+INTERVAL 8 HOUR)")){
                q.setString(1,ExportCsv.hash(token));q.setString(2,login);q.setLong(3,account.userId());q.setString(4,account.role().name());q.setString(5,stamp);q.setString(6,epoch);q.executeUpdate();
            }c.commit();
        }
        return new Login(token,account);
    }
    /**
     * Server-only minting/binding of a managed-export session from verified core {@link ExportScopeBridge.ExportAuthority}.
     * Enforces durable core login + epoch fence before and after writing {@code managed.sessions}, serializes
     * per-actor active-session updates via an advisory lock, and refuses to resurrect a used {@code login_id}.
     */
    public ExportScopeBridge.MintedExportSession mintFromCoreAuthority(ExportScopeBridge.ExportAuthority authority) throws Exception {
        if(authority==null||(authority.role()!=Role.ADMIN&&authority.role()!=Role.ACCOUNTANT))throw new Rejected(DENIED);
        if(coreFence!=null){
            verifyCoreFence(authority.loginId(),authority.actorUserId(),authority.username(),authority.role(),authority.credentialStamp());
        }
        String token=token();
        String tokenHash=ExportCsv.hash(token);
        try(var c=sessions.open()){
            boolean lockAcquired=false;
            try{
                try(var q=c.prepareStatement("SELECT GET_LOCK(CONCAT('bm-export-actor-session:',DATABASE(),':',?),5)")){
                    q.setLong(1,authority.actorUserId());
                    try(var r=q.executeQuery()){
                        if(!r.next()||r.getInt(1)!=1)throw new Rejected(BUSY);
                        lockAcquired=true;
                    }
                }
                c.setTransactionIsolation(Connection.TRANSACTION_READ_COMMITTED);
                c.setAutoCommit(false);
                try{
                    try(var q=c.prepareStatement("SELECT 1 FROM backend_epoch WHERE id=1 AND epoch=? FOR SHARE")){
                        q.setString(1,epoch);
                        try(var r=q.executeQuery()){if(!r.next())throw new Rejected(DENIED);}
                    }
                    try(var q=c.prepareStatement("SELECT 1 FROM sessions WHERE login_id=? LIMIT 1")){
                        q.setString(1,authority.loginId());
                        try(var r=q.executeQuery()){if(r.next())throw new Rejected(DENIED);}
                    }
                    try(var q=c.prepareStatement("UPDATE sessions SET active=0 WHERE actor=? AND active=1")){
                        q.setLong(1,authority.actorUserId());
                        q.executeUpdate();
                    }
                    try(var q=c.prepareStatement("INSERT INTO sessions(token_hash,login_id,actor,role,credential_stamp,epoch,active,expires) VALUES(?,?,?,?,?,?,1,UTC_TIMESTAMP(6)+INTERVAL 8 HOUR)")){
                        q.setString(1,tokenHash);
                        q.setString(2,authority.loginId());
                        q.setLong(3,authority.actorUserId());
                        q.setString(4,authority.role().name());
                        q.setString(5,authority.credentialStamp());
                        q.setString(6,epoch);
                        q.executeUpdate();
                    }
                    c.commit();
                }catch(SQLIntegrityConstraintViolationException duplicate){
                    try{c.rollback();}catch(SQLException ignored){}
                    throw new Rejected(DENIED);
                }catch(Exception failure){
                    try{c.rollback();}catch(SQLException ignored){}
                    throw failure;
                }finally{
                    try{c.setAutoCommit(true);}catch(SQLException ignored){}
                }
            }finally{
                if(lockAcquired){
                    try(var q=c.prepareStatement("DO RELEASE_LOCK(CONCAT('bm-export-actor-session:',DATABASE(),':',?))")){
                        q.setLong(1,authority.actorUserId());
                        q.execute();
                    }catch(SQLException ignored){}
                }
            }
        }
        if(coreFence!=null){
            try{
                verifyCoreFence(authority.loginId(),authority.actorUserId(),authority.username(),authority.role(),authority.credentialStamp());
            }catch(Exception failure){
                try{revokeTokenHash(tokenHash);}catch(SQLException ignored){}
                throw failure;
            }
        }
        return new ExportScopeBridge.MintedExportSession(token,authority);
    }

    public void revokeByLoginId(String loginId)throws SQLException {
        if(loginId==null||loginId.isBlank())return;
        try(var c=sessions.open();var q=c.prepareStatement("UPDATE sessions SET active=0 WHERE login_id=? AND active=1")){
            q.setString(1,loginId);q.executeUpdate();
        }
    }

    public void revokeActiveSessionsForActor(long actorUserId)throws SQLException {
        if(actorUserId<=0L)return;
        try(var c=sessions.open();var q=c.prepareStatement("UPDATE sessions SET active=0 WHERE actor=? AND active=1")){
            q.setLong(1,actorUserId);q.executeUpdate();
        }
    }

    public void revokeTokenHash(String tokenHash)throws SQLException {
        if(tokenHash==null||!tokenHash.matches("[0-9a-f]{64}"))return;
        try(var c=sessions.open();var q=c.prepareStatement("UPDATE sessions SET active=0 WHERE token_hash=? AND active=1")){
            q.setString(1,tokenHash);q.executeUpdate();
        }
    }

    private void verifyCoreFence(String loginId,long actorId,String username,Role role,String credentialStamp)throws Exception {
        try(var a=coreFence.open();var q=a.prepareStatement("SELECT u.username,u.role,u.password_hash,u.trang_thai,cs.actor_user_id,cs.username,cs.role,cs.epoch,cs.active FROM users u JOIN core_sessions cs ON cs.actor_user_id=u.id WHERE u.id=? AND cs.login_id=?")){
            q.setLong(1,actorId);q.setString(2,loginId);
            try(var r=q.executeQuery()){
                if(!r.next())throw new Rejected(DENIED);
                String dbUser=r.getString(1),dbRole=r.getString(2),dbHash=r.getString(3),dbState=r.getString(4);
                long csActor=r.getLong(5);String csUser=r.getString(6),csRole=r.getString(7),csEpoch=r.getString(8);boolean csActive=r.getBoolean(9);
                if(!"ACTIVE".equals(dbState)||!role.name().equals(dbRole)||!(dbRole.equals("ADMIN")||dbRole.equals("ACCOUNTANT"))||!username.equals(dbUser)||!credentialStamp.equals(ExportCsv.hash(dbHash))||!csActive||!epoch.equals(csEpoch)||csActor!=actorId||!username.equals(csUser)||!dbRole.equals(csRole)){
                    throw new Rejected(DENIED);
                }
            }
        }
    }

    public Identity require(Connection c,String token,boolean lock)throws Exception {
        if(!TrustedAuthWire.isValidBearerFormat(token))throw new Rejected(DENIED);
        long actor;String login,role,stamp;
        try(var q=c.prepareStatement("SELECT s.actor,s.login_id,s.role,s.credential_stamp FROM sessions s JOIN backend_epoch e ON e.id=1 AND e.epoch=s.epoch WHERE s.token_hash=? AND s.active=1 AND s.epoch=? AND s.expires>UTC_TIMESTAMP(6)"+(lock?" FOR SHARE":""))){
            q.setString(1,ExportCsv.hash(token));q.setString(2,epoch);try(var r=q.executeQuery()){if(!r.next())throw new Rejected(DENIED);actor=r.getLong(1);login=r.getString(2);role=r.getString(3);stamp=r.getString(4);}
        }
        if(!(role.equals("ADMIN")||role.equals("ACCOUNTANT")))throw new Rejected(DENIED);
        if(coreFence!=null){
            try(var a=coreFence.open();var q=a.prepareStatement("SELECT u.username,u.role,u.password_hash,u.trang_thai,cs.actor_user_id,cs.username,cs.role,cs.epoch,cs.active FROM users u JOIN core_sessions cs ON cs.actor_user_id=u.id WHERE u.id=? AND cs.login_id=?")){
                q.setLong(1,actor);q.setString(2,login);
                try(var r=q.executeQuery()){
                    if(!r.next())throw new Rejected(DENIED);
                    String dbUser=r.getString(1),dbRole=r.getString(2),dbHash=r.getString(3),dbState=r.getString(4);
                    long csActor=r.getLong(5);String csUser=r.getString(6),csRole=r.getString(7),csEpoch=r.getString(8);boolean csActive=r.getBoolean(9);
                    if(!"ACTIVE".equals(dbState)||!role.equals(dbRole)||!stamp.equals(ExportCsv.hash(dbHash))||!csActive||!epoch.equals(csEpoch)||csActor!=actor||!dbUser.equals(csUser)||!dbRole.equals(csRole)){
                        throw new Rejected(DENIED);
                    }
                    return new Identity(actor,login,Role.valueOf(role),dbUser);
                }
            }
        }
        try(var a=accounts.open();var q=a.prepareStatement("SELECT username,role,password_hash,trang_thai FROM users WHERE id=?")){
            q.setLong(1,actor);try(var r=q.executeQuery()){
                if(!r.next()||!r.getString(4).equals("ACTIVE")||!role.equals(r.getString(2))||!stamp.equals(ExportCsv.hash(r.getString(3)))||!(role.equals("ADMIN")||role.equals("ACCOUNTANT")))throw new Rejected(DENIED);
                return new Identity(actor,login,Role.valueOf(role),r.getString(1));
            }
        }
    }
    public void logout(String token)throws Exception {
        try(var c=sessions.open()){
            require(c,token,false);
            try(var q=c.prepareStatement("UPDATE sessions SET active=0 WHERE token_hash=?")){q.setString(1,ExportCsv.hash(token));q.executeUpdate();}
        }
    }
    /** Hold the authoritative account row (and durable core session fence when enabled) through a commit/unsent chunk. */
    public AutoCloseable guard(Connection sessionConnection,String token)throws Exception {
        var identity=require(sessionConnection,token,true);String stamp;
        try(var q=sessionConnection.prepareStatement("SELECT credential_stamp FROM sessions WHERE token_hash=?")){q.setString(1,ExportCsv.hash(token));try(var r=q.executeQuery()){if(!r.next())throw new Rejected(DENIED);stamp=r.getString(1);}}
        if(coreFence!=null){
            var c=coreFence.open();
            try{
                c.setTransactionIsolation(Connection.TRANSACTION_READ_COMMITTED);
                c.setAutoCommit(false);
                // Strict #90 lock order: users FOR SHARE first, then core_sessions FOR SHARE.
                try(var q=c.prepareStatement("SELECT username,role,password_hash,trang_thai FROM users WHERE id=? FOR SHARE")){
                    q.setLong(1,identity.actor());
                    try(var r=q.executeQuery()){
                        if(!r.next()||!identity.username().equals(r.getString(1))||!r.getString(2).equals(identity.role().name())||!ExportCsv.hash(r.getString(3)).equals(stamp)||!"ACTIVE".equals(r.getString(4))){
                            throw new Rejected(DENIED);
                        }
                    }
                }
                try(var q=c.prepareStatement("SELECT actor_user_id,username,role,epoch,active FROM core_sessions WHERE login_id=? FOR SHARE")){
                    q.setString(1,identity.login());
                    try(var r=q.executeQuery()){
                        if(!r.next()||r.getLong(1)!=identity.actor()||!identity.username().equals(r.getString(2))||!identity.role().name().equals(r.getString(3))||!epoch.equals(r.getString(4))||!r.getBoolean(5)){
                            throw new Rejected(DENIED);
                        }
                    }
                }
            }catch(Exception failure){
                try{c.rollback();}catch(SQLException ignored){}
                c.close();
                throw failure;
            }
            return ()->{try{c.rollback();}finally{c.close();}};
        }
        var c=accounts.open();c.setAutoCommit(false);
        try(var q=c.prepareStatement("SELECT role,password_hash,trang_thai FROM users WHERE id=? FOR SHARE")){
            q.setLong(1,identity.actor());try(var r=q.executeQuery()){if(!r.next()||!r.getString(1).equals(identity.role().name())||!r.getString(3).equals("ACTIVE")||!ExportCsv.hash(r.getString(2)).equals(stamp))throw new Rejected(DENIED);}
        }catch(Exception failure){c.close();throw failure;}
        return ()->{try{c.rollback();}finally{c.close();}};
    }
}
