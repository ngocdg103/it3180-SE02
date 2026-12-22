package com.bluemoon.services;

import com.bluemoon.models.UtilityConfirmFullRequest;
import com.bluemoon.models.UtilityFilter;
import com.bluemoon.models.UtilityObligationView;
import com.bluemoon.models.UtilityPage;
import com.bluemoon.models.UtilityRecordRequest;
import com.bluemoon.models.UtilityResult;

/** US-023 shared utility service port consumed by Dev-3 UI and implemented by Dev-2 Service. */
public interface UtilityService {
    UtilityResult<UtilityPage<UtilityObligationView>> listByProviderPeriodHousehold(UtilityFilter filter);
    UtilityResult<UtilityObligationView> getObligation(long obligationId);
    UtilityResult<UtilityObligationView> recordObligation(UtilityRecordRequest request);
    UtilityResult<UtilityObligationView> confirmFullReceipt(UtilityConfirmFullRequest request);
}
