package com.bluemoon.services;
import com.bluemoon.dao.ResidentStatisticsRepository;
import com.bluemoon.models.*;
import java.util.*;
import java.util.concurrent.atomic.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class LeadStatisticsCaptureRaceTest {
 private final Account actor=new Account(31,"staff1","Synthetic",Role.ADMIN);
 private ResidentStatisticsService.Outcome run(int changeAtLookup,boolean relogin) {
  AtomicInteger lookups=new AtomicInteger(),calls=new AtomicInteger();SessionContext.setCurrentUser(actor);
  long original=SessionContext.sessionIdFor(actor);
  try {
   var service=new ResidentStatisticsServiceImpl(filter->{calls.incrementAndGet();return new ResidentStatisticsRepository.Snapshot(List.of());},
    new RoleBasedAuthorizationService(null),SessionContext::getCurrentUser,expected->{
     if(lookups.incrementAndGet()==changeAtLookup){SessionContext.clear();if(relogin)SessionContext.setCurrentUser(new Account(actor.userId(),actor.username(),actor.hoTen(),actor.role()));}
     return SessionContext.sessionIdFor(expected);
    });
   var result=service.summarize(new ResidentStatisticsService.Filter(null,null,null,null));
   System.out.println("CAPTURE_REVIEW lookup="+changeAtLookup+" relogin="+relogin+" original="+original+" current="+SessionContext.sessionIdFor(actor)+" repositoryCalls="+calls.get()+" outcome="+result.outcome());
   return result.outcome();
  }finally{SessionContext.clear();}
 }
 @Test void logoutBetweenInitialPrincipalAndGenerationDenies(){assertEquals(ResidentStatisticsService.Outcome.DENIED,run(1,false));}
 @Test void sameAccountReplacementBetweenInitialPrincipalAndGenerationMustNotRebind(){assertEquals(ResidentStatisticsService.Outcome.DENIED,run(1,true));}
 @Test void sameAccountReplacementBetweenFinalPrincipalAndGenerationDenies(){assertEquals(ResidentStatisticsService.Outcome.DENIED,run(2,true));}
}
