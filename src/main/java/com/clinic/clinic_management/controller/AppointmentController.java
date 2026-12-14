package com.clinic.clinic_management.controller;

import com.clinic.clinic_management.dto.AppointmentDtos.*;
import com.clinic.clinic_management.service.AppointmentService;
import com.clinic.clinic_management.service.AuthService;
import com.clinic.clinic_management.service.PatientAccessService;
import com.clinic.clinic_management.service.StaffAccess;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/appointments")
public class AppointmentController {

    private final AppointmentService appointmentService;
    private final PatientAccessService patientAccessService;
    private final AuthService authService;

    @Autowired
    public AppointmentController(AppointmentService appointmentService,
                                 PatientAccessService patientAccessService,
                                 AuthService authService) {
        this.appointmentService = appointmentService;
        this.patientAccessService = patientAccessService;
        this.authService = authService;
    }

    /**
     * UC-LH01: Xem khung giờ trống của bác sĩ
     */
    @GetMapping("/slots")
    public ResponseEntity<?> getDoctorSlots(
            @RequestParam Long doctorId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date
    ) {
        try {
            DoctorSlotSummaryDto summary = appointmentService.getDoctorAvailableSlots(doctorId, date);
            return ResponseEntity.ok(summary);
        } catch (SecurityException e) {
            return ResponseEntity.status(403).body(Map.of("success", false, "message", String.valueOf(e.getMessage())));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("success", false, "message", e.getMessage()));
        }
    }

    /**
     * Các khoa khám có thể đặt lịch, kèm thông tin khoa đã có bác sĩ hay chưa
     */
    @GetMapping("/departments")
    public ResponseEntity<?> getBookingDepartments() {
        return ResponseEntity.ok(appointmentService.getBookingDepartments());
    }

    /**
     * Giờ bắt đầu của khung giờ khám cuối cùng trong ngày
     */
    @GetMapping("/last-slot")
    public ResponseEntity<?> getLastSlot() {
        return ResponseEntity.ok(Map.of("lastSlotStart", appointmentService.getLastSlotStart()));
    }

    /**
     * Danh sách bác sĩ có thể đặt lịch theo ngày và chuyên khoa
     */
    @GetMapping("/doctors")
    public ResponseEntity<?> getAvailableDoctors(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
            @RequestParam(required = false) Long departmentId
    ) {
        try {
            List<DoctorOptionDto> list = appointmentService.getAvailableDoctors(date, departmentId);
            return ResponseEntity.ok(list);
        } catch (SecurityException e) {
            return ResponseEntity.status(403).body(Map.of("success", false, "message", String.valueOf(e.getMessage())));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("success", false, "message", e.getMessage()));
        }
    }

    /**
     * UC-LH02: Đặt lịch hẹn (Bệnh nhân, Lễ tân)
     */
    @PostMapping
    public ResponseEntity<?> bookAppointment(
            @RequestBody CreateAppointmentRequest req,
            @RequestParam(required = false) Long userId
    ) {
        try {
            Long actorId = authService.resolveActorId(userId);
            if (req.getPatientId() != null) patientAccessService.requirePatientAccess(req.getPatientId(), StaffAccess.ANY_STAFF);
            AppointmentResponse res = appointmentService.bookAppointment(req, actorId);
            return ResponseEntity.ok(res);
        } catch (SecurityException e) {
            return ResponseEntity.status(403).body(Map.of("success", false, "message", String.valueOf(e.getMessage())));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("success", false, "message", e.getMessage()));
        }
    }

    /**
     * UC-LH03: Xác nhận lịch hẹn (Lễ tân)
     */
    @PutMapping("/{id}/confirm")
    public ResponseEntity<?> confirmAppointment(
            @PathVariable Long id,
            @RequestBody(required = false) ConfirmAppointmentRequest req,
            @RequestParam(required = false) Long userId
    ) {
        try {
            patientAccessService.requireStaff(StaffAccess.APPOINTMENT);
            AppointmentResponse res = appointmentService.confirmAppointment(id, req, authService.resolveActorId(userId));
            return ResponseEntity.ok(res);
        } catch (SecurityException e) {
            return ResponseEntity.status(403).body(Map.of("success", false, "message", String.valueOf(e.getMessage())));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("success", false, "message", e.getMessage()));
        }
    }

    /**
     * UC-LH04: Đổi giờ lịch hẹn (Bệnh nhân, Lễ tân)
     */
    @PutMapping("/{id}/reschedule")
    public ResponseEntity<?> rescheduleAppointment(
            @PathVariable Long id,
            @RequestBody RescheduleAppointmentRequest req,
            @RequestParam(required = false) Long userId
    ) {
        try {
            requireAppointmentAccess(id, StaffAccess.APPOINTMENT);
            AppointmentResponse res = appointmentService.rescheduleAppointment(id, req, authService.resolveActorId(userId));
            return ResponseEntity.ok(res);
        } catch (SecurityException e) {
            return ResponseEntity.status(403).body(Map.of("success", false, "message", String.valueOf(e.getMessage())));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("success", false, "message", e.getMessage()));
        }
    }

    /**
     * UC-LH05: Hủy lịch hẹn (Bệnh nhân, Lễ tân)
     */
    @PutMapping("/{id}/cancel")
    public ResponseEntity<?> cancelAppointment(
            @PathVariable Long id,
            @RequestBody(required = false) CancelAppointmentRequest req,
            @RequestParam(required = false) Long userId
    ) {
        try {
            requireAppointmentAccess(id, StaffAccess.APPOINTMENT);
            AppointmentResponse res = appointmentService.cancelAppointment(id, req, authService.resolveActorId(userId));
            return ResponseEntity.ok(res);
        } catch (SecurityException e) {
            return ResponseEntity.status(403).body(Map.of("success", false, "message", String.valueOf(e.getMessage())));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("success", false, "message", e.getMessage()));
        }
    }

    /**
     * UC-LH06: Gửi nhắc lịch hẹn (SMS/email) (Lễ tân, Hệ thống)
     */
    @PostMapping("/{id}/reminders")
    public ResponseEntity<?> sendReminder(
            @PathVariable Long id,
            @RequestBody(required = false) SendReminderRequest req,
            @RequestParam(required = false) Long userId
    ) {
        try {
            patientAccessService.requireStaff(StaffAccess.APPOINTMENT);
            AppointmentReminderDto res = appointmentService.sendReminder(id, req, authService.resolveActorId(userId));
            return ResponseEntity.ok(res);
        } catch (SecurityException e) {
            return ResponseEntity.status(403).body(Map.of("success", false, "message", String.valueOf(e.getMessage())));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("success", false, "message", e.getMessage()));
        }
    }

    /**
     * Xem danh sách các lần nhắc lịch của lịch hẹn
     */
    @GetMapping("/{id}/reminders")
    public ResponseEntity<?> getAppointmentReminders(@PathVariable Long id) {
        try {
            requireAppointmentAccess(id, StaffAccess.ANY_STAFF);
            List<AppointmentReminderDto> list = appointmentService.getRemindersByAppointmentId(id);
            return ResponseEntity.ok(list);
        } catch (SecurityException e) {
            return ResponseEntity.status(403).body(Map.of("success", false, "message", String.valueOf(e.getMessage())));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("success", false, "message", e.getMessage()));
        }
    }

    /**
     * Lấy danh sách lịch hẹn của bệnh nhân theo patientId hoặc userId
     */
    @GetMapping("/patient/{patientId}")
    public ResponseEntity<?> getAppointmentsByPatientPath(@PathVariable Long patientId) {
        try {
            Long effectivePatientId = patientAccessService.resolvePatientId(patientId, StaffAccess.ANY_STAFF);
            List<AppointmentResponse> list = appointmentService.getAppointments(
                    null, null, null, null, null, effectivePatientId, null
            );
            return ResponseEntity.ok(list);
        } catch (SecurityException e) {
            return ResponseEntity.status(403).body(Map.of("success", false, "message", String.valueOf(e.getMessage())));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("success", false, "message", e.getMessage()));
        }
    }

    /**
     * UC-LH07: Xem danh sách lịch hẹn trong ngày (Lễ tân, Bác sĩ)
     */
    @GetMapping
    public ResponseEntity<?> getAppointments(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
            @RequestParam(required = false) Long doctorId,
            @RequestParam(required = false) Long departmentId,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) Long patientId,
            @RequestParam(required = false) Long userId
    ) {
        try {
            Long actorId = authService.resolveActorId(userId);
            // Bệnh nhân chỉ thấy lịch hẹn của chính mình
            Long visiblePatientId = patientAccessService.isStaff(StaffAccess.ANY_STAFF) ? patientId : patientAccessService.ownPatientId();
            List<AppointmentResponse> list = appointmentService.getAppointments(
                    date, doctorId, departmentId, status, keyword, visiblePatientId, actorId
            );
            return ResponseEntity.ok(list);
        } catch (SecurityException e) {
            return ResponseEntity.status(403).body(Map.of("success", false, "message", String.valueOf(e.getMessage())));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("success", false, "message", e.getMessage()));
        }
    }

    /**
     * Thống kê lịch hẹn theo ngày
     */
    @GetMapping("/stats")
    public ResponseEntity<?> getAppointmentStats(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date
    ) {
        try {
            AppointmentStatsDto stats = appointmentService.getAppointmentStats(date);
            return ResponseEntity.ok(stats);
        } catch (SecurityException e) {
            return ResponseEntity.status(403).body(Map.of("success", false, "message", String.valueOf(e.getMessage())));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("success", false, "message", e.getMessage()));
        }
    }

    /**
     * Lấy chi tiết lịch hẹn theo ID
     */
    @GetMapping("/{id}")
    public ResponseEntity<?> getAppointmentById(@PathVariable Long id) {
        try {
            AppointmentResponse res = requireAppointmentAccess(id, StaffAccess.ANY_STAFF);
            return ResponseEntity.ok(res);
        } catch (SecurityException e) {
            return ResponseEntity.status(403).body(Map.of("success", false, "message", String.valueOf(e.getMessage())));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("success", false, "message", e.getMessage()));
        }
    }

    /**
     * UC-LH08: Xử lý bệnh nhân không đến (no-show) (Lễ tân)
     */
    @PutMapping("/{id}/no-show")
    public ResponseEntity<?> markNoShow(
            @PathVariable Long id,
            @RequestBody(required = false) NoShowRequest req,
            @RequestParam(required = false) Long userId
    ) {
        try {
            patientAccessService.requireStaff(StaffAccess.APPOINTMENT);
            AppointmentResponse res = appointmentService.markNoShow(id, req, authService.resolveActorId(userId));
            return ResponseEntity.ok(res);
        } catch (SecurityException e) {
            return ResponseEntity.status(403).body(Map.of("success", false, "message", String.valueOf(e.getMessage())));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("success", false, "message", e.getMessage()));
        }
    }

    private AppointmentResponse requireAppointmentAccess(Long appointmentId, String... staffAuthorities) {
        AppointmentResponse appointment = appointmentService.getAppointmentById(appointmentId);
        patientAccessService.requirePatientAccess(appointment.getPatientId(), staffAuthorities);
        return appointment;
    }
}
