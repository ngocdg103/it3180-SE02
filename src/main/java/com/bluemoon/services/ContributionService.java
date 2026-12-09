package com.bluemoon.services;

import com.bluemoon.models.*;
import com.bluemoon.dao.ContributionRepository.Recorded;
import java.util.List;

/** Proposed interface for Dev-3 ACK; public methods authorize from live session. No DAO in UI. */
public interface ContributionService {
    ContributionResult<ContributionCampaign> createCampaign(ContributionCampaign campaign);
    ContributionResult<Recorded> record(Contribution contribution);
    ContributionResult<List<ContributionCampaign>> listCampaigns();
    ContributionResult<List<Contribution>> listContributions(String campaignCode);
}
