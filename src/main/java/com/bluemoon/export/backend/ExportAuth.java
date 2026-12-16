package com.bluemoon.export.backend;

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
    private final ExportDatabase.Connections accounts,sessions;
    private final String epoch;
    private static final SecureRandom RANDOM=new SecureRandom();
    private static final String DUMMY=BCrypt.hashpw(UUID.randomUUID().toString(),BCrypt.gensalt(10));
    public ExportAuth(ExportDatabase.Connections accounts,ExportDatabase.Connections sessions,String epoch){this.accounts=accounts;this.sessions=sessions;this.epoch=epoch;}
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
    public Identity require(Connection c,String token,boolean lock)throws Exception {
        if(token==null||!token.matches("[A-Za-z0-9_-]{43}"))throw new Rejected(DENIED);
        long actor;String login,role,stamp;
        try(var q=c.prepareStatement("SELECT s.actor,s.login_id,s.role,s.credential_stamp FROM sessions s JOIN backend_epoch e ON e.id=1 AND e.epoch=s.epoch WHERE s.token_hash=? AND s.active=1 AND s.epoch=? AND s.expires>UTC_TIMESTAMP(6)"+(lock?" FOR SHARE":""))){
            q.setString(1,ExportCsv.hash(token));q.setString(2,epoch);try(var r=q.executeQuery()){if(!r.next())throw new Rejected(DENIED);actor=r.getLong(1);login=r.getString(2);role=r.getString(3);stamp=r.getString(4);}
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
    /** Hold the authoritative account row through a commit/unsent chunk; role/password changes linearize after it. */
    public AutoCloseable guard(Connection sessionConnection,String token)throws Exception {
        var identity=require(sessionConnection,token,true);String stamp;
        try(var q=sessionConnection.prepareStatement("SELECT credential_stamp FROM sessions WHERE token_hash=?")){q.setString(1,ExportCsv.hash(token));try(var r=q.executeQuery()){r.next();stamp=r.getString(1);}}
        var c=accounts.open();c.setAutoCommit(false);
        try(var q=c.prepareStatement("SELECT role,password_hash,trang_thai FROM users WHERE id=? FOR SHARE")){
            q.setLong(1,identity.actor());try(var r=q.executeQuery()){if(!r.next()||!r.getString(1).equals(identity.role().name())||!r.getString(3).equals("ACTIVE")||!ExportCsv.hash(r.getString(2)).equals(stamp))throw new Rejected(DENIED);}
        }catch(Exception failure){c.close();throw failure;}
        return ()->{try{c.rollback();}finally{c.close();}};
    }
}
