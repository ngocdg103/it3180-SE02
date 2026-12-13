package com.bluemoon.models;

public record ResidenceVerification(long residentId, ResidenceVerificationStatus status, String evidenceReference,
    String evidenceSha256, String verifiedBy) { }
