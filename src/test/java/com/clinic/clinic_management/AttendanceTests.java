package com.clinic.clinic_management;

import com.clinic.clinic_management.dto.AppointmentDtos.CreateAppointmentRequest;
import com.clinic.clinic_management.dto.StaffSchedulingDtos.*;
import com.clinic.clinic_management.entity.Staff;
import com.clinic.clinic_management.entity.StaffSchedule;
import com.clinic.clinic_management.entity.User;
import com.clinic.clinic_management.repository.*;
import com.clinic.clinic_management.service.AppointmentService;
import com.clinic.clinic_management.service.KeycloakAdminClient;
import com.clinic.clinic_management.service.StaffSchedulingService;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.util.AopTestUtils;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/** Chấm công theo ca với giờ giả lập. Dữ liệu được rollback sau mỗi test. Ca: 1 = 7-12h, 2 = 13-18h, 3 = 18-21h. */
@SpringBootTest
@Transactional
class AttendanceTests {

	private static final LocalDate DAY = LocalDate.of(2031, 3, 5);

	@MockitoBean
	private KeycloakAdminClient keycloakAdminClient;
	@Autowired
	private StaffSchedulingService service;
	@Autowired
	private UserRepository userRepository;
	@Autowired
	private RoleRepository roleRepository;
	@Autowired
	private StaffRepository staffRepository;
	@Autowired
	private StaffScheduleRepository scheduleRepository;
	@Autowired
	private EntityManager entityManager;
	@Autowired
	private AppointmentService appointmentService;
	@Autowired
	private PatientRepository patientRepository;

	private Long userId;
	private Long staffId;
	private Long adminId;

	@BeforeEach
	void setUp() {
		userId = user("chamcong_nv", "receptionist");
		adminId = user("chamcong_admin", "admin"); // không có hồ sơ nhân viên
		staffId = staff(userId, "CC001");
	}

	@AfterEach
	void restoreClock() {
		setClock(Clock.systemDefaultZone());
	}

	private Long user(String username, String role) {
		User user = new User();
		user.setUsername(username);
		user.setEmail(username + "@testclinic.vn");
		user.setPasswordHash("x");
		user.setIsActive(true);
		user.setRoles(new java.util.HashSet<>(Set.of(roleRepository.findByCode(role).orElseThrow())));
		return userRepository.saveAndFlush(user).getId();
	}

	private Long staff(Long userId, String code) {
		Staff staff = new Staff();
		staff.setUserId(userId);
		staff.setStaffCode(code);
		staff.setFullName("Nhân viên " + code);
		staff.setGender("FEMALE");
		return staffRepository.saveAndFlush(staff).getId();
	}

	private StaffSchedule schedule(long shiftId, String status) {
		StaffSchedule s = new StaffSchedule();
		s.setStaffId(staffId);
		s.setShiftId(shiftId);
		s.setWorkDate(DAY);
		s.setStatus(status);
		return scheduleRepository.saveAndFlush(s);
	}

	private void setClock(Clock clock) {
		Object target = AopTestUtils.getTargetObject(service);
		ReflectionTestUtils.setField(target, "clock", clock);
	}

	private void at(LocalDate date, String time) {
		ZoneId zone = ZoneId.systemDefault();
		setClock(Clock.fixed(date.atTime(LocalTime.parse(time)).atZone(zone).toInstant(), zone));
	}

	private AttendanceResponse in(String time) {
		at(DAY, time);
		return service.checkIn(userId, null, "test");
	}

	private AttendanceResponse out(String time) {
		at(DAY, time);
		return service.checkOut(userId, null, "test");
	}

	private List<AttendanceResponse> history() {
		entityManager.flush();
		return service.getMyAttendance(userId, DAY, DAY);
	}

	@Test
	void checkInWithoutShiftIsUnscheduled() {
		assertEquals("UNSCHEDULED", in("14:37").status);
		AttendanceResponse done = out("16:00");
		assertEquals("UNSCHEDULED", done.status);
		assertEquals(83, done.workedMinutes);
		assertThrows(IllegalArgumentException.class, () -> in("16:05"));
	}

	@Test
	void eachShiftIsRecordedSeparatelyAndWorkedTimeStaysInsideShift() {
		schedule(2, "SCHEDULED");
		schedule(1, "SCHEDULED");
		AttendanceResponse morning = in("06:40");
		assertEquals("Ca sáng", morning.shiftName);
		assertEquals("ON_TIME", morning.status);
		assertThrows(IllegalArgumentException.class, () -> in("08:00"));
		assertEquals(300, out("12:10").workedMinutes);
		assertEquals("CHECK_IN", service.getTodayAttendance(userId).action);

		AttendanceResponse afternoon = in("13:20");
		assertEquals("Ca chiều", afternoon.shiftName);
		assertEquals("LATE", afternoon.status);
		assertEquals(20, afternoon.lateMinutes);
		assertEquals("LATE_AND_EARLY_LEAVE", out("17:00").status);
		assertEquals("DONE", service.getTodayAttendance(userId).action);
		assertEquals(2, history().size());
	}

	@Test
	void cancelledShiftIsIgnored() {
		schedule(1, "CANCELLED");
		assertEquals("UNSCHEDULED", in("07:00").status);
		at(DAY, "22:00");
		assertEquals(1, history().size());
	}

	@Test
	void missedShiftIsAbsentOnlyAfterItEnds() {
		schedule(1, "SCHEDULED");
		at(DAY, "11:59");
		assertTrue(history().isEmpty());
		at(DAY, "12:01");
		assertEquals("ABSENT", history().get(0).status);
		assertTrue(service.getAllAttendances(DAY, DAY, null, staffId).stream().anyMatch(a -> "ABSENT".equals(a.status)));
	}

	@Test
	void oneCheckOutCoversConsecutiveShifts() {
		schedule(2, "SCHEDULED");
		schedule(3, "SCHEDULED");
		in("13:00");
		out("21:00");
		List<AttendanceResponse> rows = history();
		assertEquals(2, rows.size());
		assertTrue(rows.stream().allMatch(r -> "ON_TIME".equals(r.status)));
		assertEquals(480, rows.stream().mapToInt(r -> r.workedMinutes).sum());
	}

	@Test
	void lateCheckOutDoesNotConsumeNextShift() {
		schedule(1, "SCHEDULED");
		schedule(2, "SCHEDULED");
		in("07:00");
		assertEquals("Ca sáng", out("13:05").shiftName);
		assertEquals("Ca chiều", in("13:06").shiftName);
	}

	@Test
	void managerFixesForgottenCheckOutAndAbsence() {
		schedule(1, "SCHEDULED");
		StaffSchedule afternoon = schedule(2, "SCHEDULED");
		Long morningId = in("07:00").id;
		at(DAY.plusDays(1), "08:00");
		assertTrue(history().stream().anyMatch(r -> r.missingCheckOut));

		AttendanceAdjustRequest req = new AttendanceAdjustRequest();
		req.attendanceId = morningId;
		req.checkInTime = LocalTime.of(7, 0);
		req.checkOutTime = LocalTime.of(12, 0);
		assertThrows(IllegalArgumentException.class, () -> service.adjustAttendance(req, adminId, "test"), "Thiếu lý do");
		req.reason = "Quên check-out";
		assertThrows(RuntimeException.class, () -> service.adjustAttendance(req, userId, "test"), "Nhân viên không được sửa công");
		AttendanceResponse fixed = service.adjustAttendance(req, adminId, "test");
		assertEquals(300, fixed.workedMinutes);
		assertFalse(fixed.missingCheckOut);
		assertEquals("chamcong_admin", fixed.adjustedByName);

		AttendanceAdjustRequest absent = new AttendanceAdjustRequest();
		absent.scheduleId = afternoon.getId();
		absent.checkInTime = LocalTime.of(13, 0);
		absent.checkOutTime = LocalTime.of(12, 0);
		absent.reason = "Quên chấm cả ca";
		assertThrows(IllegalArgumentException.class, () -> service.adjustAttendance(absent, adminId, "test"));
		absent.checkOutTime = LocalTime.of(18, 0);
		assertEquals("ON_TIME", service.adjustAttendance(absent, adminId, "test").status);
		assertTrue(history().stream().noneMatch(r -> "ABSENT".equals(r.status)));
		assertThrows(IllegalArgumentException.class, () -> service.cancelSchedule(afternoon.getId(), adminId, "test"));
	}

	@Test
	void managerCannotAdjustOwnAttendance() {
		Long managerId = user("chamcong_ql", "manager");
		staff(managerId, "CC002");
		at(DAY, "09:00");
		AttendanceAdjustRequest req = new AttendanceAdjustRequest();
		req.attendanceId = service.checkIn(managerId, null, "test").id;
		req.checkInTime = LocalTime.of(7, 0);
		req.reason = "Tự sửa";
		assertThrows(IllegalArgumentException.class, () -> service.adjustAttendance(req, managerId, "test"));
	}

	@Test
	void adminWithoutStaffProfileApprovesLeaveByDate() {
		StaffSchedule morning = schedule(1, "SCHEDULED");
		StaffSchedule afternoon = schedule(2, "SCHEDULED");
		LeaveSwapCreateRequest leave = new LeaveSwapCreateRequest();
		leave.requestType = "LEAVE";
		leave.leaveDate = DAY;
		leave.reason = "Gia đình";
		Long id = service.createLeaveSwapRequest(leave, userId, "test").id;

		LeaveSwapReviewRequest review = new LeaveSwapReviewRequest();
		review.status = "APPROVED";
		assertEquals("chamcong_admin", service.reviewLeaveSwapRequest(id, review, adminId, "test").reviewerName);
		entityManager.flush(); // kiểm tra khóa ngoại người duyệt
		assertEquals("CANCELLED", scheduleRepository.findById(morning.getId()).orElseThrow().getStatus());
		assertEquals("CANCELLED", scheduleRepository.findById(afternoon.getId()).orElseThrow().getStatus());
		at(DAY, "23:00");
		assertTrue(history().isEmpty(), "Nghỉ có phép không tính là vắng");
		assertThrows(IllegalArgumentException.class, () -> service.reviewLeaveSwapRequest(id, review, adminId, "test"));

		at(DAY, "08:00");
		ScheduleCreateRequest evening = new ScheduleCreateRequest();
		evening.staffId = staffId;
		evening.shiftId = 3L;
		evening.workDate = DAY;
		assertThrows(IllegalArgumentException.class, () -> service.createSchedule(evening, adminId, "test"));
	}

	@Test
	void endedShiftCannotBeScheduled() {
		at(DAY, "12:00");
		assertTrue(assertThrows(IllegalArgumentException.class, () -> service.createSchedule(shiftFor(staffId, null), adminId, "test"))
				.getMessage().contains("đã kết thúc"));
		at(DAY, "11:59"); // ca đang diễn ra vẫn xếp được người thay
		assertEquals("SCHEDULED", service.createSchedule(shiftFor(staffId, null), adminId, "test").status);
	}

	@Test
	void cancelledShiftIsKeptClosesBookingAndCanBeReopened() {
		Long doctorId = doctor("cc_bs6", 1L);
		assertFalse(appointmentService.getDoctorAvailableSlots(doctorId, DAY).getSlots().isEmpty(), "Chưa phân ca: giờ chuẩn");
		at(DAY, "06:00");
		Long id = service.createSchedule(shiftFor(doctorId, null), adminId, "test").id;

		CreateAppointmentRequest booking = new CreateAppointmentRequest();
		booking.setPatientId(patientRepository.findAll().get(0).getId());
		booking.setDoctorId(doctorId);
		booking.setAppointmentDate(DAY);
		booking.setAppointmentTime(LocalTime.of(14, 0));
		booking.setBookingChannel("DIRECT_WALKIN");
		assertThrows(IllegalArgumentException.class, () -> appointmentService.bookAppointment(booking, adminId), "Ngoài ca");
		booking.setAppointmentTime(LocalTime.of(8, 0));
		appointmentService.bookAppointment(booking, adminId);
		entityManager.flush();
		assertEquals(1, service.countPendingAppointments(id));

		service.cancelSchedule(id, adminId, "test");
		assertEquals("CANCELLED", scheduleRepository.findById(id).orElseThrow().getStatus());
		assertThrows(IllegalArgumentException.class, () -> service.cancelSchedule(id, adminId, "test"));
		assertTrue(appointmentService.getDoctorAvailableSlots(doctorId, DAY).getSlots().isEmpty(), "Đã hủy ca thì không nhận hẹn");
		booking.setAppointmentTime(LocalTime.of(9, 0));
		assertThrows(IllegalArgumentException.class, () -> appointmentService.bookAppointment(booking, adminId));

		assertEquals(id, service.createSchedule(shiftFor(doctorId, null), adminId, "test").id);
		assertFalse(appointmentService.getDoctorAvailableSlots(doctorId, DAY).getSlots().isEmpty());
	}

	private ScheduleCreateRequest shiftFor(Long staff, Long room) {
		ScheduleCreateRequest req = new ScheduleCreateRequest();
		req.staffId = staff;
		req.shiftId = 1L;
		req.workDate = DAY;
		req.roomId = room;
		return req;
	}

	private Long doctor(String name, Long departmentId) {
		Staff staff = staffRepository.findById(staff(user(name, "doctor"), name.toUpperCase())).orElseThrow();
		staff.setDepartmentId(departmentId);
		return staffRepository.saveAndFlush(staff).getId();
	}

	@Test
	void doctorShiftUsesRoomOfOwnDepartment() {
		// Khoa 1 có một phòng (P101), khoa 5 có hai phòng, khoa 4 chưa có phòng
		Long first = doctor("cc_bs1", 1L);
		assertThrows(IllegalArgumentException.class, () -> service.createSchedule(shiftFor(first, 2L), adminId, "test"), "Phòng khoa khác");
		ScheduleResponse schedule = service.createSchedule(shiftFor(first, null), adminId, "test");
		assertEquals("P101", schedule.roomNumber);

		Long second = doctor("cc_bs2", 1L);
		assertThrows(IllegalArgumentException.class, () -> service.createSchedule(shiftFor(second, null), adminId, "test"), "Hết phòng");
		// Ca đã hủy thì trả phòng cho người khác
		StaffSchedule cancelled = scheduleRepository.findById(schedule.id).orElseThrow();
		cancelled.setStatus("CANCELLED");
		scheduleRepository.saveAndFlush(cancelled);
		assertEquals("P101", service.createSchedule(shiftFor(second, 1L), adminId, "test").roomNumber);

		String roomA = service.createSchedule(shiftFor(doctor("cc_bs3", 5L), null), adminId, "test").roomNumber;
		String roomB = service.createSchedule(shiftFor(doctor("cc_bs4", 5L), null), adminId, "test").roomNumber;
		assertEquals(Set.of("P001", "P002"), Set.of(roomA, roomB));
		// Database đang chạy có thể đã thêm phòng cho khoa 4: tạm chuyển các phòng đó sang khoa 8 (hoàn tác cùng test)
		entityManager.createNativeQuery("UPDATE clinic_rooms SET department_id = 8 WHERE department_id = 4").executeUpdate();
		assertNull(service.createSchedule(shiftFor(doctor("cc_bs5", 4L), null), adminId, "test").roomNumber);
		// Nhân sự khác không bị gắn phòng
		assertNull(service.createSchedule(shiftFor(staffId, null), adminId, "test").roomNumber);
	}
}
