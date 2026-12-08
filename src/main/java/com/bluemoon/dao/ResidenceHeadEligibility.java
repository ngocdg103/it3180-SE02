package com.bluemoon.dao;

import java.sql.*;

/** An unresolved PO category is BLOCKED, not silently accepted/reclassified as an approved business rule. */
public final class ResidenceHeadEligibility {
    private ResidenceHeadEligibility() { }
    public static boolean blocked(Connection c,long id)throws SQLException {
        try(var tables=c.getMetaData().getTables(c.getCatalog(),null,"residence_changes",new String[]{"TABLE"})){
            if(!tables.next())return true; // No US-004 history cannot establish approved eligibility.
        }
        ResidenceTimeline.State state;
        try{state=ResidenceTimeline.current(c,id,true);}catch(BaselineUnavailableException|ResidenceTimeline.Invalid unverified){return true;}
        return state==null || (state.after()!=com.bluemoon.models.ResidenceStatus.THUONG_TRU
            &&state.after()!=com.bluemoon.models.ResidenceStatus.TAM_TRU);
    }
}
