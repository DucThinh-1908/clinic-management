package com.clinic.clinic_management.controller;

import com.clinic.clinic_management.dto.MedicalExaminationDtos.MedicalRecordSummaryDto;
import com.clinic.clinic_management.service.MedicalExaminationService;
import com.clinic.clinic_management.service.PatientAccessService;
import com.clinic.clinic_management.service.StaffAccess;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/medical-records")
public class MedicalRecordController {

    private final MedicalExaminationService medicalExaminationService;
    private final PatientAccessService patientAccessService;

    @Autowired
    public MedicalRecordController(MedicalExaminationService medicalExaminationService,
                                   PatientAccessService patientAccessService) {
        this.medicalExaminationService = medicalExaminationService;
        this.patientAccessService = patientAccessService;
    }

    /**
     * Lấy danh sách bệnh án toàn phòng khám (cho Bác sĩ, Điều dưỡng, Quản trị viên)
     */
    @GetMapping
    public ResponseEntity<List<MedicalRecordSummaryDto>> getAllMedicalRecords(
            @RequestParam(required = false) String query) {
        List<MedicalRecordSummaryDto> list = medicalExaminationService.getAllMedicalRecords(query);
        return ResponseEntity.ok(list);
    }

    /**
     * Lấy danh sách bệnh án theo bệnh nhân hoặc tài khoản người dùng bệnh nhân
     */
    @GetMapping("/patient/{patientId}")
    public ResponseEntity<List<MedicalRecordSummaryDto>> getMedicalRecordsByPatient(
            @PathVariable Long patientId) {
        Long effectivePatientId = patientAccessService.resolvePatientId(patientId, StaffAccess.ANY_STAFF);
        List<MedicalRecordSummaryDto> list = medicalExaminationService.getPatientMedicalHistory(effectivePatientId);
        return ResponseEntity.ok(list);
    }

    /**
     * Lấy chi tiết bệnh án theo ID
     */
    @GetMapping("/{id}")
    public ResponseEntity<?> getMedicalRecordDetail(@PathVariable Long id) {
        try {
            MedicalRecordSummaryDto record = medicalExaminationService.getMedicalRecordById(id);
            patientAccessService.requirePatientAccess(record.getPatientId(), StaffAccess.ANY_STAFF);
            return ResponseEntity.ok(record);
        } catch (IllegalArgumentException e) {
            return ResponseEntity.notFound().build();
        }
    }
}
