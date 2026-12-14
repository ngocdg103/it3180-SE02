package com.bluemoon.services;

import com.bluemoon.dao.ContributionRepository;
import com.bluemoon.models.Contribution;
import com.bluemoon.models.ContributionCampaign;
import java.util.List;

/**
 * US-010 UI boundary (Dev-2 injects this; fake in UI tests). Never throws for business/permission/DB outcomes.
 * Writes: ACCOUNTANT only. Reads: ADMIN, ACCOUNTANT. RESIDENT / no session: DENIED.
 * DTO constructors validate fields (IllegalArgumentException with a field code) before a call is made.
 */
public interface ContributionService {
    ContributionResult<ContributionCampaign> createCampaign(ContributionCampaign campaign);
    /** Retry with the SAME requestId and payload: replay returns the original (replayed=true), never a duplicate. */
    ContributionResult<ContributionRepository.Recorded> record(Contribution contribution);
    ContributionResult<List<ContributionCampaign>> listCampaigns();
    ContributionResult<List<Contribution>> listContributions(String campaignCode);
}
