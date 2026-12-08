package com.bluemoon.services;

import com.bluemoon.models.ResidentEditForm;
import com.bluemoon.models.ResidentSnapshot;

/**
 * Proposed additive US-003 contract; existing US-002 implementations remain compatible.
 * Calls block and must run outside the JavaFX thread. Service checks VIEW/UPDATE before data access.
 * No changeStatus here: the PO's US-003 allowlist assigns lifecycle changes to US-004.
 */
public interface ResidentUpdateService extends ResidentService {
    ResidentResult<ResidentSnapshot> get(long residentId);
    ResidentResult<ResidentSnapshot> update(ResidentEditForm form);
}
