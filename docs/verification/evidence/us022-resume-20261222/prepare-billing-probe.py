from pathlib import Path
r=Path('V:/it3180-SE02');w=r/'.worktrees/us022-vehicle-dao'
s=(w/'src/test/java/com/bluemoon/dao/VehicleMySqlIT.java').read_text(encoding='utf-8').replace('VehicleMySqlIT','LeadBillingWiringMySqlIT')
at=s.index('    private static void await(CountDownLatch latch)')
extra='''
    private void billingSetup(boolean enabled,String activation) throws Exception {
        sql("SET FOREIGN_KEY_CHECKS=0");
        try(Connection c=open();Statement st=c.createStatement()) {
            st.execute("SET FOREIGN_KEY_CHECKS=0");st.executeUpdate("DELETE FROM fee_rates");st.executeUpdate("DELETE FROM fee_types");
            st.executeUpdate("DELETE FROM vehicle_billing_config");
            st.executeUpdate("INSERT INTO vehicle_billing_config VALUES(1,'"+activation+"',"+(enabled?1:0)+",'lead-v1','MOTO','CAR','LEGACY',UTC_TIMESTAMP(6))");
            st.executeUpdate("INSERT INTO fee_types(ma_loai_thu,ten_loai_thu,loai_thu,phuong_thuc_tinh,trang_thai) VALUES ('MOTO','Moto synthetic','BAT_BUOC','THEO_XE_MAY','DANG_AP_DUNG'),('CAR','Car synthetic','BAT_BUOC','THEO_O_TO','DANG_AP_DUNG'),('LEGACY','Legacy synthetic','BAT_BUOC','THEO_CAN_HO','DANG_AP_DUNG')");
            st.executeUpdate("INSERT INTO fee_rates(ma_loai_thu,don_gia,ngay_ap_dung) VALUES ('MOTO',100,'2020-01-01'),('CAR',500,'2020-01-01'),('LEGACY',50,'2020-01-01')");
            st.execute("SET FOREIGN_KEY_CHECKS=1");
        }
        successful(service(dao).register(new VehicleRegisterRequest(UUID.randomUUID(),"WIRE-11",VehicleType.MOTO,"H1",SERVICE_FROM,null)));
    }
    private com.bluemoon.services.BillingServiceImpl billingService() {
        return new com.bluemoon.services.BillingServiceImpl(new BillingDAO(LeadBillingWiringMySqlIT::restrictedConnection),Clock.fixed(Instant.parse("2030-01-15T00:00:00Z"),ZoneOffset.UTC));
    }
    @Test void activeBillingMustLoadVerifiedVehicleSources() throws Exception {
        billingSetup(true,"2030-01");
        new BillingDAO(LeadBillingWiringMySqlIT::restrictedConnection).inTransaction(tx->{tx.acquireFence();
            assertTrue(tx.loadVehicleBillingConfig().orElseThrow().featureEnabled());
            var inputs=tx.loadInputs(YearMonth.of(2030,1));
            assertTrue(inputs.households().stream().allMatch(h->h.vehicleSource() instanceof VehicleBillingSource.Verified),"Active configuration must load Verified sources, including verified zero");
            tx.rollbackOnly();return null;});
    }
    @Test void activeGeneratePeriodMustPersistVehicleSourcesAndReplaceLegacy() throws Exception {
        billingSetup(true,"2030-01");var result=billingService().generatePeriod("2030-01");
        System.out.println("BILLING_WIRING activeGenerate="+result.status());
        assertEquals(com.bluemoon.services.BillingResult.Status.SUCCESS,result.status(),"Real billing activation must generate vehicle charges");
        assertTrue(count("invoice_vehicle_line_sources")>0,"Issued vehicle charges require immutable source references");
        try(Connection c=open()){assertEquals(0,number(c,"SELECT COUNT(*) FROM invoice_lines WHERE ma_loai_thu='LEGACY'"));}
    }
    @Test void preactivationMustKeepLegacyAndAvoidVehicleFees() throws Exception {
        billingSetup(true,"2030-02");var result=billingService().generatePeriod("2030-01");
        System.out.println("BILLING_WIRING preactivationGenerate="+result.status());
        assertEquals(com.bluemoon.services.BillingResult.Status.SUCCESS,result.status(),"Preactivation retains legacy billing");
        assertEquals(0,count("invoice_vehicle_line_sources"));
    }
    @Test void disabledConfigurationMustKeepLegacyBilling() throws Exception {
        billingSetup(false,"2030-01");var result=billingService().generatePeriod("2030-01");
        assertEquals(com.bluemoon.services.BillingResult.Status.SUCCESS,result.status(),"Disabled configuration must keep legacy path");
    }
    @Test void missingConfigurationMustNotSilentlyLoadInactiveSources() throws Exception {
        billingSetup(true,"2030-01");sql("DELETE FROM vehicle_billing_config");
        new BillingDAO(LeadBillingWiringMySqlIT::restrictedConnection).inTransaction(tx->{tx.acquireFence();
            var inputs=tx.loadInputs(YearMonth.of(2030,1));
            assertTrue(inputs.households().stream().allMatch(h->h.vehicleSource() instanceof VehicleBillingSource.IncompleteData),"Missing active config cannot be treated as valid Inactive");tx.rollbackOnly();return null;});
    }
    @Test void reuseClosesTypeAndMembershipAtExactBoundary() throws Exception {
        FeeCategorySessionFixture.use(Role.ADMIN);var svc=service(dao);
        var first=successful(svc.register(new VehicleRegisterRequest(UUID.randomUUID(),"EDGE-11",VehicleType.MOTO,"H1",SERVICE_FROM,null)));
        var ended=successful(svc.endMembership(new VehicleEndRequest(UUID.randomUUID(),first.identity().vehicleId(),first.identity().vehicleVersion(),first.identity().identityRevisionId(),first.membershipRevision().membershipRevisionId(),SERVICE_END)));
        var reused=successful(svc.register(new VehicleRegisterRequest(UUID.randomUUID(),"EDGE11",VehicleType.CAR,"H2",SERVICE_END,null)));
        assertEquals(ended.identity().vehicleVersion()+1,reused.identity().vehicleVersion());assertEquals(SERVICE_END,reused.membershipRevision().validFrom());assertEquals(SERVICE_END,reused.typeRevision().validFrom());
        try(Connection c=open()) {
            for(String table:List.of("vehicle_type_revisions","vehicle_membership_revisions")) {
                try(Statement st=c.createStatement();ResultSet rr=st.executeQuery("SELECT valid_to FROM "+table+" WHERE superseded_at IS NULL AND valid_from < '2030-02-01'")) {
                    assertTrue(rr.next());assertEquals(SERVICE_END,rr.getTimestamp(1).toInstant(),table+" closure");assertFalse(rr.next());
                }
            }
        }
    }
'''
s=s[:at]+extra+s[at:]
(w/'src/test/java/com/bluemoon/dao/LeadBillingWiringMySqlIT.java').write_text(s,encoding='utf-8')
