package com.bluemoon.dao;

import com.bluemoon.models.*;
import java.sql.*;
import java.util.List;

/** Internal Service boundary: authorize before reads/writes. Service owns commit/rollback and session guard. */
public interface ContributionRepository {
    record Recorded(Contribution contribution, boolean replayed) {}
    void createCampaign(Connection transaction, ContributionCampaign campaign) throws SQLException;
    Recorded record(Connection transaction, Contribution contribution) throws SQLException;
    List<ContributionCampaign> listCampaigns(Connection connection) throws SQLException;
    List<Contribution> listContributions(Connection connection, String campaignCode) throws SQLException;
}
