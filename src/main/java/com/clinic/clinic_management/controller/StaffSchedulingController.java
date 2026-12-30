package com.clinic.clinic_management.controller;

import com.clinic.clinic_management.dto.StaffSchedulingDtos.*;
import com.clinic.clinic_management.service.AuthService;
import com.clinic.clinic_management.service.StaffSchedulingService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api")
public class StaffSchedulingController {

    @Autowired
    private StaffSchedulingService staffSchedulingService;

    @Autowired
    private AuthService authService;

    // Helper to get client IP
    private String getClientIp(HttpServletRequest request) {
        String xf = request.getHeader("X-Forwarded-For");
        if (xf != null && !xf.isEmpty()) {
            return xf.split(",")[0].trim();
        }
        return request.getRemoteAddr();
    }

    // =========================================================================
    // UC-NS01 & UC-NS02: Nhân sự (Staff)
    // =========================================================================
    @GetMapping("/staff")
    public ResponseEntity<?> getAllStaff(
            @RequestParam(required = false) String search,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) Long departmentId) {
        try {
            List<StaffResponse> list = staffSchedulingService.getAllStaff(search, status, departmentId);
            return ResponseEntity.ok(list);
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("success", false, "message", e.getMessage()));
        }
    }

    @GetMapping("/staff/{id}")
    public ResponseEntity<?> getStaffById(@PathVariable Long id) {
        try {
            StaffResponse res = staffSchedulingService.getStaffById(id);
            return ResponseEntity.ok(res);
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("success", false, "message", e.getMessage()));
        }
    }

    @GetMapping("/staff/me")
    public ResponseEntity<?> getMyStaffProfile(@RequestParam(required = false) Long userId) {
        Long actorId = authService.resolveActorId(userId);
        Long targetId = userId != null ? userId : actorId;
        // Trang quản trị xem hồ sơ nhân viên của tài khoản khác khi phân vai trò
        if (!targetId.equals(actorId)) authService.validateRoleCatalogAccess(actorId);
        return staffSchedulingService.getStaffByUserId(targetId)
                .map(s -> ResponseEntity.ok(staffSchedulingService.getStaffById(s.getId())))
                .orElse(ResponseEntity.ok(null));
    }

    @PostMapping("/staff/me")
    public ResponseEntity<?> createMyStaffProfile(@RequestBody StaffUpdateRequest req, HttpServletRequest request) {
        try {
            return ResponseEntity.ok(staffSchedulingService.createOwnStaffProfile(authService.getVerifiedUser(), req, getClientIp(request)));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("success", false, "message", String.valueOf(e.getMessage())));
        }
    }

    @PostMapping("/staff")
    public ResponseEntity<?> createStaff(
            @RequestBody StaffCreateRequest req,
            @RequestParam(required = false) Long actorUserId,
            HttpServletRequest request) {
        try {
            StaffResponse res = staffSchedulingService.createStaff(req, authService.resolveActorId(actorUserId), getClientIp(request));
            return ResponseEntity.ok(Map.of("success", true, "message", "Thêm mới hồ sơ nhân sự thành công.", "data", res));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("success", false, "message", e.getMessage()));
        }
    }

    @PutMapping("/staff/{id}")
    public ResponseEntity<?> updateStaff(
            @PathVariable Long id,
            @RequestBody StaffUpdateRequest req,
            @RequestParam(required = false) Long actorUserId,
            HttpServletRequest request) {
        try {
            StaffResponse res = staffSchedulingService.updateStaff(id, req, authService.resolveActorId(actorUserId), getClientIp(request));
            return ResponseEntity.ok(Map.of("success", true, "message", "Cập nhật hồ sơ nhân sự thành công.", "data", res));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("success", false, "message", e.getMessage()));
        }
    }

    @PatchMapping("/staff/{id}/status")
    public ResponseEntity<?> changeStaffStatus(
            @PathVariable Long id,
            @RequestBody StaffStatusRequest req,
            @RequestParam(required = false) Long actorUserId,
            HttpServletRequest request) {
        try {
            StaffResponse res = staffSchedulingService.changeStaffStatus(id, req, authService.resolveActorId(actorUserId), getClientIp(request));
            String msg = "RESIGNED".equalsIgnoreCase(req.status) ? "Đã ghi nhận thôi việc nhân sự thành công." : "Cập nhật trạng thái nhân viên thành công.";
            return ResponseEntity.ok(Map.of("success", true, "message", msg, "data", res));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("success", false, "message", e.getMessage()));
        }
    }

    // =========================================================================
    // UC-NS03: Quản lý chuyên khoa và phòng khám
    // =========================================================================
    @GetMapping({"/departments", "/staff-scheduling/departments"})
    public ResponseEntity<?> getAllDepartments() {
        return ResponseEntity.ok(staffSchedulingService.getAllDepartments());
    }

    @PostMapping("/departments")
    public ResponseEntity<?> createDepartment(
            @RequestBody DepartmentRequest req,
            @RequestParam(required = false) Long actorUserId,
            HttpServletRequest request) {
        try {
            DepartmentResponse res = staffSchedulingService.createDepartment(req, authService.resolveActorId(actorUserId), getClientIp(request));
            return ResponseEntity.ok(Map.of("success", true, "message", "Thêm chuyên khoa / phòng ban thành công.", "data", res));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("success", false, "message", e.getMessage()));
        }
    }

    @PutMapping("/departments/{id}")
    public ResponseEntity<?> updateDepartment(
            @PathVariable Long id,
            @RequestBody DepartmentRequest req,
            @RequestParam(required = false) Long actorUserId,
            HttpServletRequest request) {
        try {
            DepartmentResponse res = staffSchedulingService.updateDepartment(id, req, authService.resolveActorId(actorUserId), getClientIp(request));
            return ResponseEntity.ok(Map.of("success", true, "message", "Cập nhật thông tin chuyên khoa thành công.", "data", res));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("success", false, "message", e.getMessage()));
        }
    }

    @PatchMapping("/departments/{id}/toggle")
    public ResponseEntity<?> toggleDepartment(
            @PathVariable Long id,
            @RequestParam(required = false) Long actorUserId,
            HttpServletRequest request) {
        try {
            DepartmentResponse res = staffSchedulingService.toggleDepartmentStatus(id, authService.resolveActorId(actorUserId), getClientIp(request));
            return ResponseEntity.ok(Map.of("success", true, "message", "Thay đổi trạng thái chuyên khoa thành công.", "data", res));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("success", false, "message", e.getMessage()));
        }
    }

    // Phòng khám (Clinic rooms)
    @GetMapping({"/rooms", "/staff-scheduling/rooms"})
    public ResponseEntity<?> getAllRooms(@RequestParam(required = false) Long departmentId) {
        return ResponseEntity.ok(staffSchedulingService.getAllRooms(departmentId));
    }

    @PostMapping("/rooms")
    public ResponseEntity<?> createRoom(
            @RequestBody ClinicRoomRequest req,
            @RequestParam(required = false) Long actorUserId,
            HttpServletRequest request) {
        try {
            ClinicRoomResponse res = staffSchedulingService.createRoom(req, authService.resolveActorId(actorUserId), getClientIp(request));
            return ResponseEntity.ok(Map.of("success", true, "message", "Thêm phòng khám mới thành công.", "data", res));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("success", false, "message", e.getMessage()));
        }
    }

    @PutMapping("/rooms/{id}")
    public ResponseEntity<?> updateRoom(
            @PathVariable Long id,
            @RequestBody ClinicRoomRequest req,
            @RequestParam(required = false) Long actorUserId,
            HttpServletRequest request) {
        try {
            ClinicRoomResponse res = staffSchedulingService.updateRoom(id, req, authService.resolveActorId(actorUserId), getClientIp(request));
            return ResponseEntity.ok(Map.of("success", true, "message", "Cập nhật phòng khám thành công.", "data", res));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("success", false, "message", e.getMessage()));
        }
    }

    @PatchMapping("/rooms/{id}/toggle")
    public ResponseEntity<?> toggleRoom(
            @PathVariable Long id,
            @RequestParam(required = false) Long actorUserId,
            HttpServletRequest request) {
        try {
            ClinicRoomResponse res = staffSchedulingService.toggleRoomAvailability(id, authService.resolveActorId(actorUserId), getClientIp(request));
            return ResponseEntity.ok(Map.of("success", true, "message", "Cập nhật trạng thái sẵn sàng của phòng khám thành công.", "data", res));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("success", false, "message", e.getMessage()));
        }
    }

    // =========================================================================
    // UC-NS04 & UC-NS05: Lịch làm việc & Ca làm việc
    // =========================================================================
    @GetMapping("/shifts")
    public ResponseEntity<?> getAllShifts() {
        return ResponseEntity.ok(staffSchedulingService.getAllShifts());
    }

    @GetMapping("/schedules")
    public ResponseEntity<?> getSchedules(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate endDate,
            @RequestParam(required = false) Long departmentId,
            @RequestParam(required = false) Long staffId,
            @RequestParam(required = false) Long roomId) {
        try {
            List<ScheduleResponse> list = staffSchedulingService.getSchedules(startDate, endDate, departmentId, staffId, roomId);
            return ResponseEntity.ok(list);
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("success", false, "message", e.getMessage()));
        }
    }

    @PostMapping("/schedules")
    public ResponseEntity<?> createSchedule(
            @RequestBody ScheduleCreateRequest req,
            @RequestParam(required = false) Long actorUserId,
            HttpServletRequest request) {
        try {
            ScheduleResponse res = staffSchedulingService.createSchedule(req, authService.resolveActorId(actorUserId), getClientIp(request));
            return ResponseEntity.ok(Map.of("success", true, "message", "Phân lịch làm việc thành công.", "data", res));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("success", false, "message", e.getMessage()));
        }
    }

    @PostMapping("/schedules/batch")
    public ResponseEntity<?> batchCreateSchedules(
            @RequestBody ScheduleBatchCreateRequest req,
            @RequestParam(required = false) Long actorUserId,
            HttpServletRequest request) {
        try {
            List<ScheduleResponse> list = staffSchedulingService.batchCreateSchedules(req, authService.resolveActorId(actorUserId), getClientIp(request));
            return ResponseEntity.ok(Map.of("success", true, "message", "Đã phân lịch hàng loạt thành công (" + list.size() + " ca trực).", "data", list));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("success", false, "message", e.getMessage()));
        }
    }

    @PutMapping("/schedules/{id}")
    public ResponseEntity<?> updateSchedule(
            @PathVariable Long id,
            @RequestBody ScheduleCreateRequest req,
            @RequestParam(required = false) Long actorUserId,
            HttpServletRequest request) {
        try {
            ScheduleResponse res = staffSchedulingService.updateSchedule(id, req, authService.resolveActorId(actorUserId), getClientIp(request));
            return ResponseEntity.ok(Map.of("success", true, "message", "Cập nhật lịch làm việc thành công.", "data", res));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("success", false, "message", e.getMessage()));
        }
    }

    @DeleteMapping("/schedules/{id}")
    public ResponseEntity<?> cancelSchedule(
            @PathVariable Long id,
            @RequestParam(defaultValue = "false") boolean force,
            @RequestParam(required = false) Long actorUserId,
            HttpServletRequest request) {
        try {
            Long actorId = authService.resolveActorId(actorUserId);
            authService.validateAdminOrManager(actorId);
            long appointments = staffSchedulingService.countPendingAppointments(id);
            if (appointments > 0 && !force) {
                return ResponseEntity.status(409).body(Map.of("success", false, "needsConfirm", true,
                        "message", "Bác sĩ còn " + appointments + " lịch hẹn chưa khám trong ca này."));
            }
            staffSchedulingService.cancelSchedule(id, actorId, getClientIp(request));
            return ResponseEntity.ok(Map.of("success", true, "message", appointments == 0 ? "Đã hủy ca làm việc."
                    : "Đã hủy ca làm việc. Còn " + appointments + " lịch hẹn cần đổi bác sĩ hoặc đổi giờ."));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("success", false, "message", e.getMessage()));
        }
    }

    // =========================================================================
    // UC-NS06: Đăng ký nghỉ / đổi ca
    // =========================================================================
    @PostMapping("/leave-swap")
    public ResponseEntity<?> createLeaveSwapRequest(
            @RequestBody LeaveSwapCreateRequest req,
            @RequestParam(required = false) Long actorUserId,
            HttpServletRequest request) {
        try {
            LeaveSwapResponse res = staffSchedulingService.createLeaveSwapRequest(req, authService.resolveActorId(actorUserId), getClientIp(request));
            String typeName = "LEAVE".equalsIgnoreCase(req.requestType) ? "xin nghỉ phép" : "đổi ca trực";
            return ResponseEntity.ok(Map.of("success", true, "message", "Đã gửi yêu cầu " + typeName + " đến Quản lý xét duyệt.", "data", res));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("success", false, "message", e.getMessage()));
        }
    }

    @GetMapping("/leave-swap")
    public ResponseEntity<?> getLeaveSwapRequests(
            @RequestParam(required = false) Long actorUserId,
            @RequestParam(required = false) String status) {
        try {
            List<LeaveSwapResponse> list = staffSchedulingService.getLeaveSwapRequests(authService.resolveActorId(actorUserId), status);
            return ResponseEntity.ok(list);
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("success", false, "message", e.getMessage()));
        }
    }

    @PatchMapping("/leave-swap/{id}/review")
    public ResponseEntity<?> reviewLeaveSwapRequest(
            @PathVariable Long id,
            @RequestBody LeaveSwapReviewRequest req,
            @RequestParam(required = false) Long actorUserId,
            HttpServletRequest request) {
        try {
            LeaveSwapResponse res = staffSchedulingService.reviewLeaveSwapRequest(id, req, authService.resolveActorId(actorUserId), getClientIp(request));
            String act = "APPROVED".equalsIgnoreCase(req.status) ? "Phê duyệt" : "Từ chối";
            return ResponseEntity.ok(Map.of("success", true, "message", act + " yêu cầu thành công.", "data", res));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("success", false, "message", e.getMessage()));
        }
    }

    // =========================================================================
    // UC-NS07: Chấm công (Attendance)
    // =========================================================================
    @PostMapping("/attendance/check-in")
    public ResponseEntity<?> checkIn(
            @RequestBody(required = false) AttendanceCheckInRequest req,
            @RequestParam(required = false) Long actorUserId,
            HttpServletRequest request) {
        try {
            AttendanceResponse res = staffSchedulingService.checkIn(authService.resolveActorId(actorUserId), req, getClientIp(request));
            String statusText = switch (res.status) {
                case "UNSCHEDULED" -> "ngoài lịch, bạn chưa được xếp ca";
                case "LATE" -> res.shiftName + ", trễ " + res.lateMinutes + " phút";
                default -> res.shiftName + ", đúng giờ";
            };
            return ResponseEntity.ok(Map.of("success", true, "message", "Điểm danh Check-in thành công (" + statusText + ").", "data", res));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("success", false, "message", e.getMessage()));
        }
    }

    @PostMapping("/attendance/check-out")
    public ResponseEntity<?> checkOut(
            @RequestBody(required = false) AttendanceCheckOutRequest req,
            @RequestParam(required = false) Long actorUserId,
            HttpServletRequest request) {
        try {
            AttendanceResponse res = staffSchedulingService.checkOut(authService.resolveActorId(actorUserId), req, getClientIp(request));
            return ResponseEntity.ok(Map.of("success", true, "message", "Điểm danh Check-out kết thúc ca thành công.", "data", res));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("success", false, "message", e.getMessage()));
        }
    }

    @GetMapping("/attendance/today")
    public ResponseEntity<?> getTodayAttendance(@RequestParam(required = false) Long actorUserId) {
        try {
            return ResponseEntity.ok(staffSchedulingService.getTodayAttendance(authService.resolveActorId(actorUserId)));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("success", false, "message", e.getMessage()));
        }
    }

    @PutMapping("/attendance/adjust")
    public ResponseEntity<?> adjustAttendance(
            @RequestBody AttendanceAdjustRequest req,
            @RequestParam(required = false) Long actorUserId,
            HttpServletRequest request) {
        try {
            AttendanceResponse res = staffSchedulingService.adjustAttendance(req, authService.resolveActorId(actorUserId), getClientIp(request));
            return ResponseEntity.ok(Map.of("success", true, "message", "Đã cập nhật công của " + res.staffName + ".", "data", res));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("success", false, "message", e.getMessage()));
        }
    }

    @GetMapping("/attendance/my")
    public ResponseEntity<?> getMyAttendance(
            @RequestParam(required = false) Long actorUserId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate endDate) {
        try {
            List<AttendanceResponse> list = staffSchedulingService.getMyAttendance(authService.resolveActorId(actorUserId), startDate, endDate);
            return ResponseEntity.ok(list);
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("success", false, "message", e.getMessage()));
        }
    }

    @GetMapping("/attendance/all")
    public ResponseEntity<?> getAllAttendance(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate endDate,
            @RequestParam(required = false) Long departmentId,
            @RequestParam(required = false) Long staffId) {
        try {
            List<AttendanceResponse> list = staffSchedulingService.getAllAttendances(startDate, endDate, departmentId, staffId);
            return ResponseEntity.ok(list);
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("success", false, "message", e.getMessage()));
        }
    }
}
