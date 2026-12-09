package com.bluemoon.services;

import com.bluemoon.models.ResidenceChange;
import com.bluemoon.models.ResidenceChangeForm;
import com.bluemoon.models.ResidenceHistory;

/**
 * US-004 Service boundary used by the Dev-3 UI (WBS 2.1.2.2.2). PROPOSED contract: Dev-2 implements it
 * (2.1.2.2.1 DAO, 2.1.2.2.3 business rules/integration); the UI never decides a transition, date or head rule.
 * history: RESIDENT_PROFILE_VIEW. record: ADMIN only (AC09), atomic with history/status/household/head/audit
 * (AC05). Rejections are VALIDATION_ERROR with fieldErrors; nothing is saved on any non-SUCCESS result.
 */
public interface ResidenceService {
    ResidentResult<ResidenceHistory> history(long maNhanKhau);

    ResidentResult<ResidenceChange> record(ResidenceChangeForm form);

    /** Advisory IDs only; record rechecks history and versions under locks. ADMIN only. */
    default ResidentResult<java.util.List<Long>> headCandidates(long leavingResidentId,
            com.bluemoon.models.ResidenceEventType type, String effectiveDate) {
        return ResidentResult.failure(ResidentResult.Status.VALIDATION_ERROR,
            "Danh sách người thay chủ hộ chưa sẵn sàng.",
            java.util.Map.of(ResidenceErrors.ELIGIBILITY,"Danh sách người thay chủ hộ chưa sẵn sàng."));
    }

    default ResidentResult<ResidenceChange> correct(com.bluemoon.models.ResidenceCorrectionForm form) {
        return ResidentResult.failure(ResidentResult.Status.VALIDATION_ERROR,"API đính chính chưa sẵn sàng.",java.util.Map.of("dinh_chinh","API chưa sẵn sàng."));
    }
    default ResidentResult<com.bluemoon.models.ResidenceCorrectionPreview> previewCorrection(com.bluemoon.models.ResidenceCorrectionForm form) {
        return ResidentResult.failure(ResidentResult.Status.VALIDATION_ERROR,"Xem trước đính chính chưa sẵn sàng.",java.util.Map.of("reconciliation","Xem trước đính chính chưa sẵn sàng."));
    }
    default ResidentResult<ResidenceChange> register(com.bluemoon.models.ResidenceNewResidentForm form) {
        return ResidentResult.failure(ResidentResult.Status.VALIDATION_ERROR,"API cư dân mới chưa sẵn sàng.",java.util.Map.of("resident","API chưa sẵn sàng."));
    }
    default ResidentResult<ResidenceChange> confirmBaseline(com.bluemoon.models.ResidenceBaselineForm form) {
        return ResidentResult.failure(ResidentResult.Status.VALIDATION_ERROR,"Thiếu bằng chứng BQT.",java.util.Map.of("baseline","Thiếu bằng chứng BQT."));
    }
    default ResidentResult<com.bluemoon.models.ResidenceVerification> verification(long residentId) {
        return ResidentResult.failure(ResidentResult.Status.VALIDATION_ERROR,"Chưa xác minh.",java.util.Map.of("baseline","Chưa xác minh."));
    }
}
