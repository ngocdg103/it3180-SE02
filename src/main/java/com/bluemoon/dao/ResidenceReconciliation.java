package com.bluemoon.dao;

import com.bluemoon.models.*;
import java.sql.*;
import java.time.Instant;
import java.util.*;

/** Caller owns household/resident locks and transaction, including every audit entry. */
final class ResidenceReconciliation {
    static String apply(Connection c,ResidenceDAO dao,long correctedId,List<ResidenceTimeline.State> replay,
            Set<String> households,ResidenceCorrectionForm form,Instant effective)throws SQLException {
        return reconcile(c,dao,correctedId,replay,households,form,effective,false).error();
    }
    record Result(String error,ResidenceCorrectionPreview preview) { }
    static Result reconcile(Connection c,ResidenceDAO dao,long correctedId,List<ResidenceTimeline.State> replay,
            Set<String> households,ResidenceCorrectionForm form,Instant effective,boolean previewOnly)throws SQLException {
        if(form.replacementHead()!=null)return new Result("Cần xác nhận rõ ràng cho từng hộ bị ảnh hưởng.",null);
        var before=new TreeMap<String,List<ResidentSnapshot>>();
        var snapshots=new TreeMap<Long,ResidentSnapshot>();
        var timelines=new HashMap<Long,List<ResidenceTimeline.State>>();
        for(var household:households) {
            var members=new ArrayList<ResidentSnapshot>();
            try(var q=c.prepareStatement("SELECT ma_nhan_khau FROM residents WHERE ma_ho=? ORDER BY ma_nhan_khau FOR UPDATE")) {
                q.setString(1,household);try(var r=q.executeQuery()){while(r.next()) {
                    long id=r.getLong(1);var snapshot=ResidentUpdateDAO.read(c,id,true).orElseThrow();
                    members.add(snapshot);snapshots.put(id,snapshot);
                    var states=id==correctedId?replay:ResidenceTimeline.replay(ResidenceTimeline.load(c,id,true));
                    if(states.isEmpty())return new Result("Thiếu lịch sử cư trú đã xác minh.",null);
                    timelines.put(id,states);
                }}
            }
            before.put(household,List.copyOf(members));
        }
        if(!snapshots.containsKey(correctedId))return new Result(com.bluemoon.services.ResidenceErrors.STALE,null);
        var heads=new TreeMap<String,Long>();
        var prior=ResidenceTimeline.current(c,correctedId,true);
        var finalState=replay.get(replay.size()-1);
        boolean requiresConfirmation=!snapshots.get(correctedId).resident().maHo().equals(finalState.household())
            || terminal(prior.after())!=terminal(finalState.after());
        for(var household:households) {
            var active=new ArrayList<Long>();Long keep=null;
            for(var entry:snapshots.entrySet()) {
                var states=timelines.get(entry.getKey());var state=states.get(states.size()-1);
                if(!household.equals(state.household()))continue;
                if(state.after()!=ResidenceStatus.DA_MAT&&state.after()!=ResidenceStatus.DA_CHUYEN_DI)active.add(entry.getKey());
                // Preserve a current eligible head; never restore a historical head automatically.
                if(entry.getValue().resident().isHead()&&household.equals(entry.getValue().resident().maHo())
                    &&ResidenceHeadEligibility.present(state,household)) {
                    if(keep!=null)return new Result("Hộ đang có nhiều chủ hộ. Vui lòng kiểm tra lại.",null);
                    keep=entry.getKey();
                }
            }
            if(keep==null&&!active.isEmpty())requiresConfirmation=true;
            heads.put(household,keep);
        }
        var previews=new ArrayList<ResidenceCorrectionPreview.Household>();
        for(var household:households) {
            var after=new ArrayList<ResidenceCorrectionPreview.Member>();var eligible=new ArrayList<Long>();
            for(var entry:timelines.entrySet()) {
                var states=entry.getValue();var state=states.get(states.size()-1);
                if(household.equals(state.household())&&state.after()!=ResidenceStatus.DA_MAT&&state.after()!=ResidenceStatus.DA_CHUYEN_DI)
                    after.add(new ResidenceCorrectionPreview.Member(entry.getKey(),state.after()));
                if(ResidenceHeadEligibility.eligible(states,household,effective))eligible.add(entry.getKey());
            }
            after.sort(Comparator.comparingLong(ResidenceCorrectionPreview.Member::residentId));Collections.sort(eligible);
            previews.add(new ResidenceCorrectionPreview.Household(household,before.get(household),after,heads.get(household),eligible));
        }
        var preview=new ResidenceCorrectionPreview(previews);
        if(previewOnly)return new Result(null,preview);
        if(requiresConfirmation||!form.householdConfirmations().isEmpty()) {
            if(!form.householdConfirmations().keySet().equals(households))return new Result("Vui lòng xác nhận trước và sau cho tất cả hộ bị ảnh hưởng.",null);
            for(var household:households) {
                var confirmation=form.householdConfirmations().get(household);
                if(!confirmation.confirmed())return new Result("Cần quản trị viên xác nhận rõ ràng.",null);
                var expected=confirmation.expectedMembers();
                if(expected.size()!=before.get(household).size()||!new HashSet<>(expected).equals(new HashSet<>(before.get(household))))
                    return new Result(com.bluemoon.services.ResidenceErrors.STALE,null);
                Long selected=confirmation.selectedHead(),keep=heads.get(household);
                if(keep!=null&&!keep.equals(selected))return new Result("Phải giữ chủ hộ hiện tại còn đủ điều kiện.",null);
                boolean nonempty=timelines.values().stream().map(v->v.get(v.size()-1)).anyMatch(v->household.equals(v.household())
                    &&v.after()!=ResidenceStatus.DA_MAT&&v.after()!=ResidenceStatus.DA_CHUYEN_DI);
                if(!nonempty) {if(selected!=null)return new Result("Hộ không còn thành viên phải để trống chủ hộ.",null);}
                else if(selected==null||!timelines.containsKey(selected)
                    ||(keep==null&&!ResidenceHeadEligibility.eligible(timelines.get(selected),household,effective)))
                    return new Result(com.bluemoon.services.ResidenceErrors.INELIGIBLE,null);
                heads.put(household,selected);
            }
        }
        var versions=new HashMap<Long,Long>();
        snapshots.forEach((id,snapshot)->versions.put(id,snapshot.version()));
        // Demote first across ALL households to preserve the unique generated head key.
        for(var entry:snapshots.entrySet()) {
            var resident=entry.getValue().resident();
            if(resident.isHead()&&!Objects.equals(heads.get(resident.maHo()),entry.getKey()))
                update(c,entry.getKey(),resident.maHo(),RelationToHead.KHAC,versions);
        }
        for(var entry:snapshots.entrySet()) {
            long id=entry.getKey();var resident=entry.getValue().resident();var states=timelines.get(id);var state=states.get(states.size()-1);
            var relation=Objects.equals(heads.get(state.household()),id)?RelationToHead.CHU_HO:
                resident.isHead()?RelationToHead.KHAC:resident.quanHeChuHo();
            if(id==correctedId||!resident.maHo().equals(state.household())||relation!=resident.quanHeChuHo())update(c,id,state.household(),relation,versions);
        }
        for(var household:households) {
            Long old=before.get(household).stream().filter(v->v.resident().isHead()).map(v->v.resident().maNhanKhau()).findFirst().orElse(null);
            Long selected=heads.get(household);
            if(!Objects.equals(old,selected))dao.audit.record(c,AuditAction.HOUSEHOLD_HEAD_CHANGE,household,
                headFields(household,old,"ma_chu_ho_cu"),headFields(household,selected,"ma_chu_ho_moi"));
        }
        return new Result(null,preview);
    }
    private static boolean terminal(ResidenceStatus s) {return s==ResidenceStatus.DA_MAT||s==ResidenceStatus.DA_CHUYEN_DI;}
    private static Map<String,Object> headFields(String household,Long id,String field) {
        var fields=new LinkedHashMap<String,Object>();fields.put("ma_ho",household);if(id!=null)fields.put(field,id);return fields;
    }
    private static void update(Connection c,long id,String household,RelationToHead relation,Map<Long,Long> versions)throws SQLException {
        try(var s=c.prepareStatement("UPDATE residents SET ma_ho=?,quan_he_chu_ho=? WHERE ma_nhan_khau=? AND version=?")) {
            s.setString(1,household);s.setString(2,relation.name());s.setLong(3,id);s.setLong(4,versions.get(id));if(s.executeUpdate()!=1)throw new SQLException("Resident changed");
        }
        versions.put(id,ResidentUpdateDAO.read(c,id,true).orElseThrow().version());
    }
}
