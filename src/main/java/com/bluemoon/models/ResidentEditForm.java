package com.bluemoon.models;

/** US-003 allowlist. Residence status, household and move-in date belong to US-004. */
public record ResidentEditForm(long residentId, long expectedVersion, String hoTen, String ngaySinh,
                               Gender gioiTinh, String soCccd, Long replacementHeadId,
                               Long replacementHeadVersion, boolean confirmHeadReplacement) { }
