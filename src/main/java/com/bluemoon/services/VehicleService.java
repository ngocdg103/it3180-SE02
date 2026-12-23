package com.bluemoon.services;

import com.bluemoon.models.VehicleCorrectRequest;
import com.bluemoon.models.VehicleEndRequest;
import com.bluemoon.models.VehicleRegisterRequest;
import com.bluemoon.models.VehicleResult;
import com.bluemoon.models.VehicleTransferRequest;
import com.bluemoon.models.VehicleViewRow;
import java.util.List;

/** US-022 shared vehicle service port consumed by Dev-3 UI and implemented by Dev-1 Service. */
public interface VehicleService {
    VehicleResult<List<VehicleViewRow>> listByHousehold(String maHo);
    VehicleResult<VehicleViewRow> register(VehicleRegisterRequest request);
    VehicleResult<VehicleViewRow> endMembership(VehicleEndRequest request);
    VehicleResult<VehicleViewRow> transfer(VehicleTransferRequest request);
    VehicleResult<VehicleViewRow> correct(VehicleCorrectRequest request);
}
