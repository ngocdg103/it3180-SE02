package com.bluemoon.models;

import java.util.List;

/** Server-computed before/after; client chooses only where retainedHead is null and members remain. */
public record ResidenceCorrectionPreview(List<Household> households) {
    public ResidenceCorrectionPreview { households=List.copyOf(households); }
    public record Member(long residentId, ResidenceStatus status) { }
    public record Household(String household, List<ResidentSnapshot> beforeMembers,
            List<Member> afterMembers, Long retainedHead, List<Long> eligibleReplacementHeads) {
        public Household { beforeMembers=List.copyOf(beforeMembers);afterMembers=List.copyOf(afterMembers);
            eligibleReplacementHeads=List.copyOf(eligibleReplacementHeads); }
    }
}
