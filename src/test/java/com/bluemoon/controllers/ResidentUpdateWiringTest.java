package com.bluemoon.controllers;

import com.bluemoon.config.AppShellDatabaseFixture;
import com.bluemoon.dao.ResidentUpdateRepository;
import com.bluemoon.models.*;
import com.bluemoon.services.*;
import com.bluemoon.views.*;
import org.junit.jupiter.api.*;
import java.time.LocalDate;
import java.util.Optional;
import static org.junit.jupiter.api.Assertions.*;

/** Composition contract only: real navigator + Service, scripted update Repository, unavailable JDBC. */
class ResidentUpdateWiringTest {
    private HouseholdNavigator navigator;
    @BeforeAll static void toolkit() throws Exception {ResidentPanelUiTest.toolkit();}
    @AfterEach void cleanup() throws Exception {
        ResidentPanelUiTest.fx(() -> {if(navigator!=null)navigator.close();});FeeCategorySessionFixture.use(null);
    }
    private ResidentService open(Role role,ResidentUpdateRepository updates) throws Exception {
        FeeCategorySessionFixture.use(role);var connections=AppShellDatabaseFixture.unavailable();
        var modules=updates==null ? ProductionModules.create(connections) : ProductionModules.createWithResidentUpdates(connections,updates);
        var registration=modules.stream().filter(m -> m.id().equals("households")).findFirst().orElseThrow();
        assertEquals(Permission.HOUSEHOLD_VIEW,registration.permission());
        ResidentPanelUiTest.fx(() -> navigator=(HouseholdNavigator)registration.open().get());return navigator.residents();
    }
    @Test void suppliedRepositoryReachesRealUpdateServiceWithPreservedVersion() throws Exception {
        var repository=new Scripted();var service=assertInstanceOf(ResidentUpdateService.class,open(Role.ADMIN,repository));
        assertTrue(service.get(7).isSuccess());var result=service.update(form());assertTrue(result.isSuccess());
        assertEquals(1,repository.writes);assertEquals(4,repository.received.expected().version());
        assertEquals("HOUSE",repository.received.replacement().maHo());assertEquals(5,result.data().orElseThrow().version());
    }
    @Test void accountantReadRemainsPermittedButUpdateNeverReachesRepository() throws Exception {
        var repository=new Scripted();var service=assertInstanceOf(ResidentUpdateService.class,open(Role.ACCOUNTANT,repository));
        assertTrue(service.get(7).isSuccess());assertThrows(AccessDeniedException.class,() -> service.update(form()));assertEquals(0,repository.writes);
    }
    @Test void defaultFactoryEnablesRealUpdateServiceWithoutOpeningJdbc() throws Exception {
        assertInstanceOf(ResidentUpdateService.class,open(Role.ADMIN,null));
        assertThrows(NullPointerException.class,() -> ProductionModules.createWithResidentUpdates(AppShellDatabaseFixture.unavailable(),null));
    }
    private ResidentEditForm form() {return new ResidentEditForm(7,4,"Nguyễn Minh Bình","1990-01-01",Gender.NAM,"071990000099",null,null,false);}
    private static final class Scripted implements ResidentUpdateRepository {
        int writes;UpdateRequest received;
        public Optional<ResidentSnapshot> findById(long id) {return Optional.of(new ResidentSnapshot(new Resident(7,"HOUSE","Nguyễn Minh An",LocalDate.of(1990,1,1),Gender.NAM,
                "071990000098",RelationToHead.CON,LocalDate.of(2024,1,1)),4));}
        public UpdateOutcome apply(UpdateRequest request) {writes++;received=request;return new Updated(new ResidentSnapshot(request.replacement(),5));}
    }
}
