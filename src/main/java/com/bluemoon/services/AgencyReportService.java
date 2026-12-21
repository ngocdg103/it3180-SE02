package com.bluemoon.services;

import com.bluemoon.models.*;

/** One instance per view; calls run off FX. Mocks implement this same interface. */
public interface AgencyReportService {
    /** ADMIN guard before all I/O; replaces/releases old preview and document, including on failure. */
    AgencyReportResult<AgencyReportPreview> preview(AgencyReportScope scope);
    /** Fresh snapshot/session checks; durable STARTED -> stage -> recheck -> SUCCESS -> reveal. */
    AgencyReportResult<AgencyReportDocument> exportResidentsWithScope(AgencyReportRequest request);
    /** Cancel/fence first, release preview/document/listeners. Safe typed cleanup failure blocks this view. */
    AgencyReportResult<Boolean> close();
}
