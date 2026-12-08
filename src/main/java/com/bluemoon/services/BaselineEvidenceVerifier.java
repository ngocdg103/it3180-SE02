package com.bluemoon.services;

import com.bluemoon.models.ResidenceBaselineForm;

/** Trusted server-side register of BQT-approved identity/status/prior-status/evidence, never a form checkbox. */
@FunctionalInterface public interface BaselineEvidenceVerifier {
    boolean verifies(ResidenceBaselineForm form);
    default boolean allowsSyntheticTestEvidence(){return false;}
    /** Only test composition may select this mode; Service/DAO additionally require test opt-in and *_test DB. */
    static BaselineEvidenceVerifier syntheticTestOnly(java.util.function.Predicate<ResidenceBaselineForm> manifest){
        return new BaselineEvidenceVerifier(){
            public boolean verifies(ResidenceBaselineForm f){return f.evidenceKind()==com.bluemoon.models.ResidenceVerificationStatus.SYNTHETIC_TEST_ONLY&&manifest.test(f);}
            public boolean allowsSyntheticTestEvidence(){return true;}
        };
    }
    BaselineEvidenceVerifier UNAVAILABLE = form -> false;
}
