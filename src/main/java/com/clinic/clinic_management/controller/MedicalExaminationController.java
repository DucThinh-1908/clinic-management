package com.clinic.clinic_management.controller;

import com.clinic.clinic_management.dto.MedicalExaminationDtos.*;
import com.clinic.clinic_management.entity.ClinicalService;
import com.clinic.clinic_management.entity.ServiceCategory;
import com.clinic.clinic_management.service.MedicalExaminationService;
import com.clinic.clinic_management.entity.Staff;
import com.clinic.clinic_management.repository.StaffRepository;
import com.clinic.clinic_management.service.AuthService;
import com.clinic.clinic_management.service.PatientAccessService;
import com.clinic.clinic_management.service.RecordAccessLogService;
import com.clinic.clinic_management.service.StaffAccess;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/medical-examination")
public class MedicalExaminationController {

    private final MedicalExaminationService medicalExaminationService;
    private final PatientAccessService patientAccessService;

    private final AuthService authService;
    private final StaffRepository staffRepository;
    private final RecordAccessLogService recordAccessLogService;

    public MedicalExaminationController(MedicalExaminationService medicalExaminationService, PatientAccessService patientAccessService,
                                        AuthService authService, StaffRepository staffRepository,
                                        RecordAccessLogService recordAccessLogService) {
        this.patientAccessService = patientAccessService;
        this.medicalExaminationService = medicalExaminationService;
        this.authService = authService;
        this.staffRepository = staffRepository;
        this.recordAccessLogService = recordAccessLogService;
    }

    /** Hồ sơ nhân viên của người đang đăng nhập, hoặc null nếu tài khoản không gắn với nhân viên nào */
    private Long currentStaffId() {
        return staffRepository.findByUserId(authService.getVerifiedUser().getId()).map(Staff::getId).orElse(null);
    }

    private boolean isAdmin() {
        return patientAccessService.isStaff("ROLE_ADMIN");
    }

    /** Bệnh án đã kết thúc chỉ do bác sĩ phụ trách hoặc quản trị sửa; ca đang khám thì bác sĩ nhận chuyển vẫn làm tiếp được */
    private void requireEditable(Long recordId) {
        if (recordId == null || isAdmin()) return;
        MedicalRecordSummaryDto record = medicalExaminationService.getMedicalRecordById(recordId);
        if ("COMPLETED".equals(record.getStatus()) && !java.util.Objects.equals(record.getDoctorId(), currentStaffId())) {
            throw new SecurityException("Truy cập bị từ chối: Bệnh án đã kết thúc chỉ bác sĩ phụ trách hoặc quản trị viên được sửa.");
        }
    }

    // =========================================================================
    // UC-KB01: GHI NHẬN SINH HIỆU (ĐIỀU DƯỠNG)
    // =========================================================================
    @PostMapping("/vital-signs")
    public ResponseEntity<VitalSignResponse> recordVitalSigns(@RequestBody VitalSignRequest req) {
        VitalSignResponse response = medicalExaminationService.recordVitalSigns(req);
        return ResponseEntity.ok(response);
    }

    @GetMapping("/vital-signs/patient/{patientId}")
    public ResponseEntity<VitalSignResponse> getLatestVitalSigns(@PathVariable Long patientId) {
        return medicalExaminationService.getLatestVitalSigns(patientAccessService.resolvePatientId(patientId, StaffAccess.EXAMINATION_VIEW))
                .map(ResponseEntity::ok)
                .orElse(ResponseEntity.noContent().build());
    }

    @GetMapping("/vital-signs/history/{patientId}")
    public ResponseEntity<List<VitalSignResponse>> getVitalSignsHistory(@PathVariable Long patientId) {
        return ResponseEntity.ok(medicalExaminationService.getVitalSignsHistory(patientAccessService.resolvePatientId(patientId, StaffAccess.EXAMINATION_VIEW)));
    }

    // =========================================================================
    // UC-KB02: XEM BỆNH ÁN & LỊCH SỬ KHÁM CỦA BỆNH NHÂN (BÁC SĨ)
    // =========================================================================
    @GetMapping("/history/patient/{patientId}")
    public ResponseEntity<List<MedicalRecordSummaryDto>> getPatientMedicalHistory(@PathVariable Long patientId) {
        Long effectivePatientId = patientAccessService.resolvePatientId(patientId, StaffAccess.EXAMINATION_VIEW);
        List<MedicalRecordSummaryDto> history = medicalExaminationService.getPatientMedicalHistory(effectivePatientId);
        recordAccessLogService.logView(null, effectivePatientId, "Xem lịch sử khám bệnh");
        return ResponseEntity.ok(history);
    }

    @GetMapping("/records/{recordId}")
    public ResponseEntity<MedicalRecordSummaryDto> getMedicalRecordById(@PathVariable Long recordId) {
        MedicalRecordSummaryDto record = medicalExaminationService.getMedicalRecordById(recordId);
        recordAccessLogService.logView(record.getRecordCode(), record.getPatientId(), "Xem bệnh án khi khám");
        return ResponseEntity.ok(record);
    }

    // =========================================================================
    // UC-KB03: GHI TRIỆU CHỨNG & CHẨN ĐOÁN (BÁC SĨ)
    // =========================================================================
    @PostMapping("/diagnosis")
    public ResponseEntity<MedicalRecordSummaryDto> saveDiagnosis(@RequestBody SaveDiagnosisRequest req) {
        if (req.getMedicalRecordId() == null) {
            // Bác sĩ phụ trách là người đang đăng nhập, không lấy số do trình duyệt gửi lên
            Long staffId = currentStaffId();
            if (staffId != null && !isAdmin()) req.setDoctorId(staffId);
        } else {
            requireEditable(req.getMedicalRecordId());
        }
        MedicalRecordSummaryDto record = medicalExaminationService.saveDiagnosis(req);
        return ResponseEntity.ok(record);
    }

    // =========================================================================
    // UC-KB04: CHỈ ĐỊNH DỊCH VỤ CẬN LÂM SÀNG (BÁC SĨ)
    // =========================================================================
    @GetMapping("/services")
    public ResponseEntity<List<ClinicalService>> getAvailableServices() {
        return ResponseEntity.ok(medicalExaminationService.getAvailableServices());
    }

    @GetMapping("/service-categories")
    public ResponseEntity<List<ServiceCategory>> getServiceCategories() {
        return ResponseEntity.ok(medicalExaminationService.getServiceCategories());
    }

    @PostMapping("/lab-orders")
    public ResponseEntity<LabOrderSummaryDto> orderClinicalServices(@RequestBody OrderLabServicesRequest req) {
        LabOrderSummaryDto order = medicalExaminationService.orderClinicalServices(req);
        return ResponseEntity.ok(order);
    }

    // =========================================================================
    // UC-KB05: XEM KẾT QUẢ CẬN LÂM SÀNG (BÁC SĨ & KỸ THUẬT VIÊN)
    // =========================================================================
    @GetMapping("/lab-orders")
    public ResponseEntity<List<LabOrderSummaryDto>> getAllLabOrders() {
        List<LabOrderSummaryDto> orders = medicalExaminationService.getAllLabOrders();
        return ResponseEntity.ok(orders);
    }

    @GetMapping("/lab-orders/record/{recordId}")
    public ResponseEntity<List<LabOrderSummaryDto>> getLabOrdersByRecord(@PathVariable Long recordId) {
        List<LabOrderSummaryDto> orders = medicalExaminationService.getLabOrdersByRecord(recordId);
        return ResponseEntity.ok(orders);
    }

    @GetMapping("/lab-orders/patient/{patientId}")
    public ResponseEntity<List<LabOrderSummaryDto>> getLabOrdersByPatient(@PathVariable Long patientId) {
        List<LabOrderSummaryDto> orders = medicalExaminationService.getLabOrdersByPatient(patientAccessService.resolvePatientId(patientId, StaffAccess.EXAMINATION_VIEW));
        return ResponseEntity.ok(orders);
    }

    @PutMapping("/lab-results")
    public ResponseEntity<LabResultItemDto> updateLabResult(@RequestBody UpdateLabResultRequest req) {
        LabResultItemDto result = medicalExaminationService.updateLabResult(req);
        return ResponseEntity.ok(result);
    }

    // =========================================================================
    // UC-KB06: HẸN TÁI KHÁM (BÁC SĨ)
    // =========================================================================
    @PostMapping("/follow-up")
    public ResponseEntity<MedicalRecordSummaryDto> scheduleFollowUp(@RequestBody ScheduleFollowUpRequest req) {
        MedicalRecordSummaryDto record = medicalExaminationService.scheduleFollowUp(req);
        return ResponseEntity.ok(record);
    }

    // =========================================================================
    // UC-KB07: KẾT THÚC PHIÊN KHÁM (BÁC SĨ)
    // =========================================================================
    @PostMapping("/complete")
    public ResponseEntity<MedicalRecordSummaryDto> completeEncounter(@RequestBody CompleteEncounterRequest req) {
        requireEditable(req.getMedicalRecordId());
        MedicalRecordSummaryDto record = medicalExaminationService.completeEncounter(req);
        return ResponseEntity.ok(record);
    }

    // =========================================================================
    // UC-KB08: IN PHIẾU KHÁM / TÓM TẮT BỆNH ÁN (BÁC SĨ, LỄ TÂN)
    // =========================================================================
    @GetMapping("/print-summary/{recordId}")
    public ResponseEntity<MedicalSummaryPrintDto> getEncounterSummaryPrint(@PathVariable Long recordId) {
        MedicalSummaryPrintDto summary = medicalExaminationService.getEncounterSummaryPrint(recordId);
        MedicalRecordSummaryDto printed = medicalExaminationService.getMedicalRecordById(recordId);
        recordAccessLogService.logView(printed.getRecordCode(), printed.getPatientId(), "In tóm tắt bệnh án");
        return ResponseEntity.ok(summary);
    }
}
