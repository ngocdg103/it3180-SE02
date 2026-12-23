from pathlib import Path
import argparse
parser=argparse.ArgumentParser(description='Generate the focused independent status probe in an isolated UI candidate checkout.')
parser.add_argument('--worktree',type=Path,default=Path.cwd())
w=parser.parse_args().worktree.resolve()
s=(w/'src/test/java/com/bluemoon/controllers/VehicleUiTest.java').read_text(encoding='utf-8')
s=s.replace('class VehicleUiTest {','class LeadVehicleStatusProbeTest {')
s=s.replace('''                    case 8 -> VehicleResult.failure(Status.AUDIT_ERROR, VehicleField.AUDIT);
                    default ->''','''                    case 8 -> VehicleResult.failure(Status.AUDIT_ERROR, VehicleField.AUDIT);
                    case 9 -> VehicleResult.failure(Status.VALIDATION_ERROR, VehicleField.REQUEST_ID);
                    case 10 -> VehicleResult.failure(Status.NOT_FOUND, VehicleField.REVISION);
                    case 11 -> VehicleResult.failure(Status.INCOMPLETE_DATA, VehicleField.REVISION);
                    default ->''')
needle='''        assertPendingLocked("AUDIT_ERROR");

        runAndAwaitIdle'''
assert needle in s
s=s.replace(needle,'''        assertPendingLocked("AUDIT_ERROR");
        runAndAwaitIdle(() -> button(ui.view(), "#vehicleRetryPendingButton").fire());
        assertPendingLocked("VALIDATION_ERROR");
        runAndAwaitIdle(() -> button(ui.view(), "#vehicleRetryPendingButton").fire());
        assertPendingLocked("NOT_FOUND");
        runAndAwaitIdle(() -> button(ui.view(), "#vehicleRetryPendingButton").fire());
        assertPendingLocked("INCOMPLETE_DATA");

        runAndAwaitIdle''')
s=s.replace('assertEquals(9, sentRequests.size())','assertEquals(12, sentRequests.size())').replace('i < 9; i++','i < 12; i++')
at=s.index('    private void runAndAwaitIdle(')
matrix='''    @Test void everyPendingStatusAndConflictSubreasonRetainsOriginalUntilSuccess() {
        var row=sampleRow(1,2,3,4,0,"SYN11",VehicleType.MOTO,"HO-SYN-01",T_DEC_01,null);
        for (Status status:Status.values()) {
            VehicleResult<VehicleViewRow> result=status==Status.SUCCESS?VehicleResult.success(row):VehicleResult.failure(status,VehicleField.NONE);
            assertEquals(status!=Status.SUCCESS,VehicleController.shouldRetainPending(true,result),"pending "+status);
            assertEquals(status==Status.UNKNOWN,VehicleController.shouldRetainPending(false,result),"fresh "+status);
        }
        for (ConflictReason reason:ConflictReason.values()) {
            VehicleResult<VehicleViewRow> result=VehicleResult.conflict(reason,VehicleField.REQUEST_ID);
            assertTrue(VehicleController.shouldRetainPending(true,result),"pending "+reason);
            assertFalse(VehicleController.shouldRetainPending(false,result),"fresh "+reason);
        }
        assertTrue(VehicleController.shouldRetainPending(true,null));
        assertTrue(VehicleController.shouldRetainPending(false,null));
    }
'''
s=s[:at]+matrix+s[at:]
(w/'src/test/java/com/bluemoon/controllers/LeadVehicleStatusProbeTest.java').write_text(s,encoding='utf-8')
