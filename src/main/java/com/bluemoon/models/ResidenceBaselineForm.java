package com.bluemoon.models;

/** Evidence refers to a BQT-verified source, not data inferred from current household counts. */
public record ResidenceBaselineForm(long residentId, ResidenceStatus confirmedStatus,
    ResidenceStatus priorPresentStatus, String evidenceReference, String evidenceSha256, String verifiedBy,
    ResidenceVerificationStatus evidenceKind) {
    /** Legacy claims do not become verified merely because a caller provided a reference. */
    public ResidenceBaselineForm(long id,ResidenceStatus status,ResidenceStatus prior,String reference,String hash,String verifier){
        this(id,status,prior,reference,hash,verifier,ResidenceVerificationStatus.UNVERIFIED);
    }
}
