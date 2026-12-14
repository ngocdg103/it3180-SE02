package com.bluemoon.services;

import com.bluemoon.config.*;
import com.bluemoon.dao.*;
import com.bluemoon.models.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.mindrot.jbcrypt.BCrypt;
import java.nio.file.*;
import java.sql.*;
import java.util.*;
import java.util.concurrent.*;
import static org.junit.jupiter.api.Assertions.*;

@EnabledIfEnvironmentVariable(named="BLUEMOON_MYSQL_TEST",matches="1")
class PersonalAccountMySqlIT {
    static DatabaseConnection db;
    static final String OLD=BCrypt.hashpw("old-secret",BCrypt.gensalt(4)),NEXT=BCrypt.hashpw(" new-secret ",BCrypt.gensalt(12));
    long id;String username;PersonalAccountDAO dao;
    static void script(String path)throws Exception{
        String text=Files.readString(Path.of(path)).replaceAll("(?m)^\\s*--.*$","");
        try(var c=db.getConnection();var s=c.createStatement()){for(String q:text.split(";"))if(!q.isBlank())s.execute(q);}
    }
    @BeforeAll static void setup()throws Exception{
        db=new DatabaseConnection(DatabaseConfig.load());try(var c=db.getConnection()){assertTrue(c.getCatalog().endsWith("_test"));assertEquals(8,c.getMetaData().getDatabaseMajorVersion());}
        script("database/schema.sql");script("database/migrations/us013_account_version.sql");script("database/migrations/us019_audit_log.sql");
    }
    @BeforeEach void seed()throws Exception{
        username="p"+UUID.randomUUID().toString().replace("-","");
        try(var c=db.getConnection();var s=c.prepareStatement("INSERT INTO users(username,password_hash,ho_ten,role,so_lan_sai) VALUES(?,?,'Original Name','RESIDENT',2)",Statement.RETURN_GENERATED_KEYS)){
            s.setString(1,username);s.setString(2,OLD);s.executeUpdate();try(var r=s.getGeneratedKeys()){r.next();id=r.getLong(1);}
        }
        SessionContext.setCurrentUser(new Account(id,username,"Original Name",Role.RESIDENT));dao=new PersonalAccountDAO(db,new SessionAuditTrail());
    }
    @AfterEach void clear(){SessionContext.clear();}
    long number(String expr)throws Exception{try(var c=db.getConnection();var s=c.createStatement();var r=s.executeQuery("SELECT "+expr+" FROM users WHERE id="+id)){r.next();return r.getLong(1);}}
    String text(String column)throws Exception{try(var c=db.getConnection();var s=c.createStatement();var r=s.executeQuery("SELECT "+column+" FROM users WHERE id="+id)){r.next();return r.getString(1);}}
    String audits()throws Exception{try(var c=db.getConnection();var s=c.createStatement();var r=s.executeQuery("SELECT action,before_data,after_data FROM audit_logs WHERE object_id='"+id+"' ORDER BY id")){var out=new StringBuilder();while(r.next())out.append(r.getString(1)).append(r.getString(2)).append(r.getString(3));return out.toString();}}
    @Test void safeViewAndNameWritePreserveIdentityCountersAndRedactAudit()throws Exception{
        for(var role:Role.values()){
            try(var c=db.getConnection();var s=c.createStatement()){s.executeUpdate("UPDATE users SET role='"+role+"' WHERE id="+id);}
            SessionContext.setCurrentUser(new Account(id,username,"Original Name",role));var before=dao.find(id).orElseThrow();
            assertFalse(before.toString().contains(OLD));
            var after=dao.inTransaction(id,before.version(),(a,w)->w.name("Tên Unicode "+role));
            assertEquals(role,after.account().role());assertEquals(username,after.account().username());assertEquals(before.version()+1,after.version());assertEquals(2,number("so_lan_sai"));assertEquals(OLD,text("password_hash"));
        }
        assertFalse(audits().contains("Original Name"));assertFalse(audits().contains("Tên Unicode"));assertTrue(audits().contains("ACCOUNT_PROFILE_UPDATE"));
    }
    @Test void auditFailureRollsBackBothWriteAndEarlierAuditEvenIfCallbackCatches()throws Exception{
        var failing=new PersonalAccountDAO(db,(c,a,o,b,n)->{new SessionAuditTrail().record(c,a,o,b,n);throw new SQLException("private fixture failure");});
        assertThrows(SQLException.class,()->failing.inTransaction(id,0,(a,w)->{try{w.name("Changed");}catch(SQLException ignored){}return null;}));
        assertEquals("Original Name",text("ho_ten"));assertEquals(0,number("version"));assertEquals("",audits());
    }
    @Test void concurrentSameVersionHasExactlyOneCommit()throws Exception{
        var pool=Executors.newFixedThreadPool(2);try{
            var start=new CountDownLatch(1);var jobs=new ArrayList<Future<Boolean>>();
            for(int i=0;i<2;i++){String name="Writer "+i;jobs.add(pool.submit(()->{start.await();try{dao.inTransaction(id,0,(a,w)->w.name(name));return true;}catch(PersonalAccountRepository.Refused e){assertEquals(PersonalAccountRepository.Refused.Reason.STALE,e.reason());return false;}}));}
            start.countDown();int wins=0;for(var f:jobs)if(f.get(15,TimeUnit.SECONDS))wins++;assertEquals(1,wins);assertEquals(1,number("version"));
        }finally{pool.shutdownNow();}
    }
    @Test void authCounterWriterInvalidatesOldProfileVersion()throws Exception{
        new AuthService(new AccountDAO(db)).login(username,"wrong-secret");
        assertEquals(3,number("so_lan_sai"));assertEquals(1,number("version"));
        var ex=assertThrows(PersonalAccountRepository.Refused.class,()->dao.inTransaction(id,0,(a,w)->w.name("Stale")));
        assertEquals(PersonalAccountRepository.Refused.Reason.STALE,ex.reason());assertEquals("Original Name",text("ho_ten"));
    }
    @Test void passwordHashWriteIsAtomicAndAuthUsesExactNewPassword()throws Exception{
        dao.inTransaction(id,0,(a,w)->{assertEquals(OLD,a.passwordHash());assertFalse(a.toString().contains(OLD));return w.passwordHash(NEXT);});
        assertEquals(NEXT,text("password_hash"));assertEquals(2,number("so_lan_sai"));assertFalse(audits().contains(NEXT));assertFalse(audits().contains("secret"));assertTrue(audits().contains("ACCOUNT_PASSWORD_CHANGE"));
        var auth=new AuthService(new AccountDAO(db));assertFalse(auth.login(username,"old-secret").isSuccess());assertTrue(auth.login(username," new-secret ").isSuccess());
        // DAO intentionally never publishes/clears session; Dev-3 must invalidate after commit.
    }
    @Test void missingLockedAndBadInputsNeverInvokeOrCommit()throws Exception{
        assertTrue(dao.find(Long.MAX_VALUE).isEmpty());
        assertThrows(PersonalAccountRepository.Refused.class,()->dao.inTransaction(Long.MAX_VALUE,0,(a,w)->{throw new AssertionError();}));
        for(String name:List.of(" ","x".repeat(51)))assertThrows(SQLException.class,()->dao.inTransaction(id,0,(a,w)->w.name(name)));
        assertThrows(SQLException.class,()->dao.inTransaction(id,0,(a,w)->w.passwordHash(OLD)));assertEquals(0,number("version"));
        try(var c=db.getConnection();var s=c.createStatement()){s.executeUpdate("UPDATE users SET trang_thai='LOCKED' WHERE id="+id);}
        var ex=assertThrows(PersonalAccountRepository.Refused.class,()->dao.inTransaction(id,1,(a,w)->{throw new AssertionError();}));assertEquals(PersonalAccountRepository.Refused.Reason.LOCKED,ex.reason());
    }
    @Test void boundaryNamesAndMigrationReapplyPreserveVersions()throws Exception{
        dao.inTransaction(id,0,(a,w)->w.name("x"));dao.inTransaction(id,1,(a,w)->w.name("越".repeat(50)));
        script("database/migrations/us013_account_version.sql");assertEquals(2,number("version"));assertEquals(50,text("ho_ten").codePointCount(0,text("ho_ten").length()));
    }
    @Test void doubleWriteOrRuntimeFailureRollBackAndWriterCannotEscape()throws Exception{
        assertThrows(SQLException.class,()->dao.inTransaction(id,0,(a,w)->{w.name("One");return w.name("Two");}));
        assertThrows(IllegalStateException.class,()->dao.inTransaction(id,0,(a,w)->{w.name("One");throw new IllegalStateException();}));
        var escaped=dao.inTransaction(id,0,(a,w)->w);assertThrows(SQLException.class,()->escaped.name("Too late"));
        assertEquals("Original Name",text("ho_ten"));assertEquals(0,number("version"));assertEquals("",audits());
    }
}
