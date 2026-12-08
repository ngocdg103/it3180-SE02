package com.bluemoon.services;

import com.bluemoon.dao.ResidentDuplicateException;
import com.bluemoon.dao.ResidentUpdateRepository;
import com.bluemoon.models.*;
import java.sql.SQLException;
import java.time.Clock;
import java.time.LocalDate;
import java.time.Period;
import java.time.format.DateTimeParseException;
import java.util.*;
import java.util.regex.Pattern;
import static com.bluemoon.services.ResidentResult.Status.*;

/** US-003 validation/RBAC and optimistic version boundary; DAO owns atomic writes and audit. */
public final class ResidentUpdateServiceImpl implements ResidentUpdateService {
    private static final Pattern NAME = Pattern.compile("[\\p{L}\\p{M}]+( [\\p{L}\\p{M}]+)*");
    private static final Pattern CCCD = Pattern.compile("[0-9]{9}|[0-9]{12}");
    private final ResidentService creation;
    private final ResidentUpdateRepository repository;
    private final AuthorizationService authorization;
    private final Clock clock;

    public ResidentUpdateServiceImpl(ResidentService creation, ResidentUpdateRepository repository,
                                     AuthorizationService authorization, Clock clock) {
        this.creation=Objects.requireNonNull(creation); this.repository=Objects.requireNonNull(repository);
        this.authorization=Objects.requireNonNull(authorization); this.clock=Objects.requireNonNull(clock);
    }
    public ResidentUpdateServiceImpl(ResidentService creation, ResidentUpdateRepository repository,
                                     AuthorizationService authorization) {
        this(creation,repository,authorization,Clock.systemDefaultZone());
    }
    @Override public ResidentResult<Resident> createForHousehold(ResidentForm form,Long confirmed) {
        return creation.createForHousehold(form,confirmed);
    }
    @Override public ResidentResult<HouseholdMembers> getHousehold(String maHo) { return creation.getHousehold(maHo); }

    @Override public ResidentResult<ResidentSnapshot> get(long residentId) {
        authorization.requirePermission(Permission.RESIDENT_PROFILE_VIEW);
        if(residentId<=0) return invalid(Map.of("resident_id","Mã nhân khẩu không hợp lệ."));
        try { return repository.findById(residentId).map(value -> ResidentResult.success("Đã tải hồ sơ nhân khẩu.",value))
                .orElseGet(ResidentUpdateServiceImpl::missing); }
        catch(SQLException | RuntimeException failure) { return systemError(); }
    }
    @Override public ResidentResult<ResidentSnapshot> update(ResidentEditForm form) {
        authorization.requirePermission(Permission.RESIDENT_PROFILE_UPDATE);
        var actor=SessionContext.getCurrentUser().orElseThrow(() -> new AccessDeniedException("Phiên đăng nhập không hợp lệ."));
        if(form==null) return invalid(Map.of("resident_id","Vui lòng chọn nhân khẩu."));
        var errors=new LinkedHashMap<String,String>(); var today=LocalDate.now(clock);
        if(form.residentId()<=0 || form.expectedVersion()<0) errors.put("resident_id","Mã hoặc phiên bản nhân khẩu không hợp lệ.");
        var name=ResidentServiceImpl.normalizeName(form.hoTen());
        if(name.length()<2 || name.length()>50 || !NAME.matcher(name).matches()) errors.put("ho_ten",ResidentServiceImpl.MSG_HO_TEN);
        LocalDate birth=null;
        try { birth=LocalDate.parse(trim(form.ngaySinh())); } catch(DateTimeParseException ignored) { }
        if(birth==null || !birth.isBefore(today)) errors.put("ngay_sinh",ResidentServiceImpl.MSG_NGAY_SINH);
        if(form.gioiTinh()==null) errors.put("gioi_tinh",ResidentServiceImpl.MSG_GIOI_TINH);
        var cccd=trim(form.soCccd());
        if(!cccd.isEmpty() && !CCCD.matcher(cccd).matches()) errors.put("so_cccd",ResidentServiceImpl.MSG_CCCD);
        if(cccd.isEmpty() && birth!=null && Period.between(birth,today).getYears()>=14)
            errors.put("so_cccd",ResidentServiceImpl.MSG_CCCD_REQUIRED);
        if(form.replacementHeadId()!=null && (form.replacementHeadId()<=0 || form.replacementHeadVersion()==null
                || form.replacementHeadVersion()<0 || !form.confirmHeadReplacement()))
            errors.put("replacement_head","Vui lòng chọn người thay và xác nhận đổi chủ hộ.");
        if(form.replacementHeadId()==null && (form.replacementHeadVersion()!=null || form.confirmHeadReplacement()))
            errors.put("replacement_head","Vui lòng chọn người thay cùng hộ.");
        if(!errors.isEmpty()) return invalid(errors);
        try {
            var found=repository.findById(form.residentId()); if(found.isEmpty()) return missing();
            var expected=found.orElseThrow(); var old=expected.resident();
            if(expected.version()!=form.expectedVersion()) return stale();
            if(birth.isAfter(old.ngayChuyenDen())) return invalid(Map.of("ngay_sinh",ResidentServiceImpl.MSG_NGAY_SINH));
            // Immutable fields always come from persistence, never the caller.
            var replacement=new Resident(old.maNhanKhau(),old.maHo(),name,birth,form.gioiTinh(),cccd.isEmpty()?null:cccd,
                    old.quanHeChuHo(),old.ngayChuyenDen());
            ResidentSnapshot newHead=null;
            if(form.replacementHeadId()!=null) {
                if(!old.isHead() || form.replacementHeadId()==old.maNhanKhau()) return invalid(Map.of("replacement_head","Người thay chủ hộ không hợp lệ."));
                var target=repository.findById(form.replacementHeadId());
                if(target.isEmpty() || !old.maHo().equals(target.orElseThrow().resident().maHo()) || target.orElseThrow().resident().isHead())
                    return invalid(Map.of("replacement_head","Người thay chủ hộ phải thuộc cùng hộ."));
                newHead=target.orElseThrow();
                if(newHead.version()!=form.replacementHeadVersion()) return stale();
                var eligibility=repository.headEligibility(newHead);
                if(eligibility==ResidentUpdateRepository.HeadEligibility.STALE) return stale();
                if(eligibility!=ResidentUpdateRepository.HeadEligibility.ELIGIBLE)
                    return invalid(Map.of("eligibility","Người thay chủ hộ cần lịch sử cư trú đã xác minh, đang thường trú hoặc tạm trú tại cùng hộ. Vui lòng tải lại hồ sơ."));
            }
            authorization.requirePermission(Permission.RESIDENT_PROFILE_UPDATE);
            if(!SessionContext.getCurrentUser().filter(actor::equals).isPresent()) throw new AccessDeniedException("Phiên đăng nhập đã thay đổi.");
            // The DAO's SessionAuditTrail obtains its own session actor; never pass caller identity.
            var outcome=repository.apply(new ResidentUpdateRepository.UpdateRequest(expected,replacement,newHead));
            if(outcome instanceof ResidentUpdateRepository.Updated updated) return ResidentResult.success("Cập nhật nhân khẩu thành công.",updated.snapshot());
            if(outcome instanceof ResidentUpdateRepository.Missing) return missing();
            if(outcome instanceof ResidentUpdateRepository.Stale) return stale();
            if(outcome instanceof ResidentUpdateRepository.Rejected rejected) return invalid(rejected.fieldErrors());
            return systemError();
        } catch(AccessDeniedException denied) { throw denied; }
        catch(ResidentDuplicateException duplicate) {
            var field=duplicate.field()==ResidentDuplicateException.Field.SO_CCCD ? "so_cccd" : "ho_ten";
            if(duplicate.field()==ResidentDuplicateException.Field.CHU_HO) field="replacement_head";
            return ResidentResult.failure(DUPLICATE,"Dữ liệu nhân khẩu bị trùng.",Map.of(field,"Dữ liệu đã tồn tại. Vui lòng kiểm tra lại."));
        } catch(SQLException | RuntimeException failure) { return systemError(); }
    }
    private static String trim(String value) {return value==null?"":value.trim();}
    private static <T> ResidentResult<T> invalid(Map<String,String> errors) {return ResidentResult.failure(VALIDATION_ERROR,"Dữ liệu không hợp lệ. Vui lòng kiểm tra lại.",errors);}
    private static <T> ResidentResult<T> stale() {return ResidentResult.failure(CONFLICT,"Hồ sơ đã thay đổi. Hãy đọc lại trước khi lưu; dữ liệu đã nhập được giữ lại.",Map.of());}
    private static <T> ResidentResult<T> missing() {return ResidentResult.failure(NOT_FOUND,"Không tìm thấy nhân khẩu.",Map.of());}
    private static <T> ResidentResult<T> systemError() {return ResidentResult.failure(SYSTEM_ERROR,"Không cập nhật được nhân khẩu. Vui lòng thử lại.",Map.of());}
}
