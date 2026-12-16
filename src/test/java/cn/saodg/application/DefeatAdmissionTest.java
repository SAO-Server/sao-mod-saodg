package cn.saodg.application;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class DefeatAdmissionTest {
    @Test void ruleChangesNeverBypassPersonalConsentOrAssetProtection() {
        assertTrue(InstanceService.safeArrival(false, false, false));
        assertFalse(InstanceService.safeArrival(true, false, false));
        assertFalse(InstanceService.safeArrival(true, true, false));
        assertFalse(InstanceService.safeArrival(true, false, true));
        assertTrue(InstanceService.safeArrival(true, true, true));
    }
}
