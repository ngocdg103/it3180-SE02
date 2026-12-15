package com.bluemoon.services;

import com.bluemoon.views.ResidentStatisticsGateway;

/**
 * US-015 (WBS 2.4.1.2.3): read-only current resident statistics aggregation service.
 *
 * <p>Implements {@link ResidentStatisticsGateway} directly for Dev-2 UI injection without any fake
 * fallback. Enforces ADMIN/ACCOUNTANT authorization before data access, reads one immutable
 * verified snapshot per request, never converts unverified/incomplete residence data into zero, and
 * performs no writes, age-group aggregation, historical/as-of queries, or export.
 */
@FunctionalInterface
public interface ResidentStatisticsService extends ResidentStatisticsGateway {
    @Override
    Result summarize(Filter filter);
}
