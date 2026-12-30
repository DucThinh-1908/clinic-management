package com.clinic.clinic_management.service;

import com.clinic.clinic_management.entity.Patient;
import com.clinic.clinic_management.repository.PatientRepository;
import org.springframework.stereotype.Service;

/**
 * Người dùng không thuộc nhóm nhân viên được phép thì chỉ chạm tới dữ liệu gắn với hồ sơ bệnh nhân của chính mình.
 * Người dùng luôn lấy từ JWT đã xác thực, không lấy từ ID trình duyệt gửi lên.
 */
@Service
public class PatientAccessService {

    /** Không trùng hồ sơ nào: tài khoản chưa có hồ sơ bệnh nhân thì nhận danh sách rỗng */
    private static final Long NO_PATIENT = -1L;

    private final AuthService authService;
    private final PatientRepository patientRepository;

    public PatientAccessService(AuthService authService, PatientRepository patientRepository) {
        this.authService = authService;
        this.patientRepository = patientRepository;
    }

    /** ID hồ sơ bệnh nhân của người đang đăng nhập */
    public Long ownPatientId() {
        return patientRepository.findByUserId(authService.getVerifiedUser().getId()).map(Patient::getId).orElse(NO_PATIENT);
    }

    /**
     * Hồ sơ được phép xem theo ID trên đường dẫn. Bệnh nhân gửi ID hồ sơ hoặc ID tài khoản của mình đều được.
     */
    public Long resolvePatientId(Long requestedId, String... staffAuthorities) {
        if (isStaff(staffAuthorities)) {
            if (patientRepository.existsById(requestedId)) return requestedId;
            return patientRepository.findByUserId(requestedId).map(Patient::getId).orElse(requestedId);
        }
        Long ownId = ownPatientId();
        if (requestedId.equals(ownId) || requestedId.equals(authService.getVerifiedUser().getId())) return ownId;
        throw new SecurityException("Truy cập bị từ chối: Bạn chỉ có quyền xem thông tin của chính mình.");
    }

    /** Chặn nếu dữ liệu thuộc về bệnh nhân khác và người gọi không phải nhân viên được phép */
    public void requirePatientAccess(Long patientId, String... staffAuthorities) {
        if (!isStaff(staffAuthorities) && !ownPatientId().equals(patientId)) {
            throw new SecurityException("Truy cập bị từ chối: Bạn chỉ có quyền thao tác trên thông tin của chính mình.");
        }
    }

    public void requireStaff(String... staffAuthorities) {
        if (!isStaff(staffAuthorities)) {
            throw new SecurityException("Truy cập bị từ chối: Chức năng này chỉ dành cho nhân viên phòng khám.");
        }
    }

    public boolean isStaff(String... staffAuthorities) {
        return authService.hasAnyAuthority(authService.getVerifiedUser().getId(), staffAuthorities);
    }
}
