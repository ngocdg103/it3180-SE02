package com.bluemoon.dao;

import com.bluemoon.models.ResidenceStatus;
import java.sql.*;
import java.time.Instant;
import java.util.List;

/** S2-HEAD-01: verified present membership both at replacement and after complete replay. */
public final class ResidenceHeadEligibility {
    private ResidenceHeadEligibility() { }
    static boolean present(ResidenceTimeline.State s,String household) {
        return s != null && household.equals(s.household())
            && (s.after()==ResidenceStatus.THUONG_TRU || s.after()==ResidenceStatus.TAM_TRU);
    }
    static boolean eligible(List<ResidenceTimeline.State> states,String household,Instant at) {
        if(states.isEmpty())return false;
        ResidenceTimeline.State then=null;
        for(var s:states)if(!s.row().effectiveAt().isAfter(at))then=s;
        return present(then,household) && present(states.get(states.size()-1),household);
    }
    public static boolean blocked(Connection c,long id)throws SQLException {
        return blocked(c,id,null,Instant.now());
    }
    static boolean blocked(Connection c,long id,String household,Instant at)throws SQLException {
        try(var tables=c.getMetaData().getTables(c.getCatalog(),null,"residence_changes",new String[]{"TABLE"})){
            if(!tables.next())return true;
        }
        try {
            var states=ResidenceTimeline.replay(ResidenceTimeline.load(c,id,true));
            if(states.isEmpty())return true;
            return !eligible(states,household==null?states.get(states.size()-1).household():household,at);
        } catch(BaselineUnavailableException|ResidenceTimeline.Invalid unverified){return true;}
    }
}
