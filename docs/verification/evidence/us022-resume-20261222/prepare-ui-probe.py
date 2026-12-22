from pathlib import Path
r=Path('V:/it3180-SE02');w=r/'.worktrees/us022-ui-delta-review'
s=(w/'src/test/java/com/bluemoon/controllers/VehicleUiTest.java').read_text(encoding='utf-8')
s=s.replace('class VehicleUiTest {','class LeadVehicleMismatchProbeTest {')
needle='''            assertFalse(button(ui.view(), "#vehicleRetryPendingButton").isVisible());
            assertFalse(button(ui.view(), "#vehicleRegisterButton").isDisabled());'''
start=s.index('// Second cycle: UNKNOWN')
before=s[:start];after=s[start:]
assert needle in after
after=after.replace(needle,'''            assertTrue(button(ui.view(), "#vehicleRetryPendingButton").isVisible(), "Payload mismatch does not reconcile the pending original payload");
            assertTrue(button(ui.view(), "#vehicleRegisterButton").isDisabled(), "Unresolved original mutation must block new writes");''',1)
(w/'src/test/java/com/bluemoon/controllers/LeadVehicleMismatchProbeTest.java').write_text(before+after,encoding='utf-8')
