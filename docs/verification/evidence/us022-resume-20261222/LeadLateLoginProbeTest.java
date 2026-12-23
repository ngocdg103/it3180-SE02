package com.bluemoon.services;
import com.bluemoon.dao.AccountRepository;
import com.bluemoon.models.*;
import javafx.application.Platform;
import org.mindrot.jbcrypt.BCrypt;
import org.junit.jupiter.api.Test;
import java.sql.SQLException;
import java.util.Optional;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import static org.junit.jupiter.api.Assertions.*;
class LeadLateLoginProbeTest {
 @Test void fxLogoutAndHeartbeatCompleteAndLateLoginMustNotRestoreSession() throws Exception {
  var ready=new CountDownLatch(1);try{Platform.startup(()->{Platform.setImplicitExit(false);ready.countDown();});}catch(IllegalStateException e){ready.countDown();}assertTrue(ready.await(5,TimeUnit.SECONDS));
  var entered=new CountDownLatch(1);var release=new CountDownLatch(1);var done=new CountDownLatch(1);var beat=new CountDownLatch(1);
  var actor=new Account(31,"admin1","Synthetic",Role.ADMIN);String hash=BCrypt.hashpw("fixture1",BCrypt.gensalt(4));
  AtomicBoolean listenerUnderAuth=new AtomicBoolean();
  AccountRepository repo=new AccountRepository(){public <T>T inTransaction(String name,Work<T> work)throws SQLException {
   T result=work.apply(Optional.of(new StoredAccount(actor,hash,State.ACTIVE,0,null)),(id,state,count,until)->{});
   entered.countDown();try{if(!release.await(10,TimeUnit.SECONDS))throw new SQLException("timeout");}catch(InterruptedException e){throw new SQLException(e);}return result;
  }};
  var auth=new AuthService(repo);var pool=Executors.newSingleThreadExecutor();
  try(var sub=SessionContext.addListener(a->{if(Thread.holdsLock(AuthService.AUTH_LOCK))listenerUnderAuth.set(true);})){
   var login=pool.submit(()->auth.login("admin1","fixture1"));assertTrue(entered.await(5,TimeUnit.SECONDS));
   Platform.runLater(()->{auth.logout();done.countDown();Platform.runLater(beat::countDown);});
   assertTrue(done.await(2,TimeUnit.SECONDS));assertTrue(beat.await(2,TimeUnit.SECONDS));assertTrue(auth.currentUser().isEmpty());
   release.countDown();var result=login.get(5,TimeUnit.SECONDS);
   System.out.println("LATE_LOGIN fxLogout=true heartbeat=true login="+result.status()+" resurrected="+auth.currentUser().isPresent()+" listenerUnderAuth="+listenerUnderAuth.get());
   assertTrue(auth.currentUser().isEmpty(),"Logout must invalidate publication of already in-flight login");
  }finally{release.countDown();pool.shutdownNow();auth.logout();}
 }
}
