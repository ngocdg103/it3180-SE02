package com.bluemoon.models;

import java.util.List;

/** Before: complete household snapshots including versions. After: explicit head (null for empty).
 * ADMIN confirms the displayed before/after; server replays and revalidates everything under locks. */
public record ResidenceHeadConfirmation(List<ResidentSnapshot> expectedMembers, Long selectedHead, boolean confirmed) {
    public ResidenceHeadConfirmation { expectedMembers = List.copyOf(expectedMembers); }
}
