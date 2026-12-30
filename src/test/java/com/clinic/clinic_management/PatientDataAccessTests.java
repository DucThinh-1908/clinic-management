package com.clinic.clinic_management;

import com.clinic.clinic_management.entity.Appointment;
import com.clinic.clinic_management.entity.MedicalRecord;
import com.clinic.clinic_management.entity.Patient;
import com.clinic.clinic_management.entity.User;
import com.clinic.clinic_management.repository.AppointmentRepository;
import com.clinic.clinic_management.repository.ClinicRoomRepository;
import com.clinic.clinic_management.repository.MedicalRecordRepository;
import com.clinic.clinic_management.repository.PatientRepository;
import com.clinic.clinic_management.repository.RoleRepository;
import com.clinic.clinic_management.repository.StaffRepository;
import com.clinic.clinic_management.repository.UserRepository;
import com.clinic.clinic_management.service.BillingService;
import com.clinic.clinic_management.service.KeycloakAdminClient;
import jakarta.servlet.Filter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.Arrays;
import java.util.Base64;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;

/**
 * Gọi API qua đúng bộ lọc bảo mật. Token giả có dạng "email|vaitro1,vaitro2". Mọi dữ liệu được rollback sau mỗi test.
 */
@SpringBootTest
@Transactional
class PatientDataAccessTests {

	private static final String PATIENT_A = "truycap_a@testclinic.vn|patient";
	private static final String PATIENT_B = "truycap_b@testclinic.vn|patient";
	private static final String GOOGLE_NEW = "truycap_moi@testclinic.vn|default-roles-clinic-realm";

	@MockitoBean
	private KeycloakAdminClient keycloakAdminClient;
	@MockitoBean
	private JwtDecoder jwtDecoder;
	// Chi kiem tra quyen truy cap, khong phu thuoc bang hoa don
	@MockitoBean
	private BillingService billingService;

	@Autowired
	private WebApplicationContext context;
	@Autowired
	private UserRepository userRepository;
	@Autowired
	private RoleRepository roleRepository;
	@Autowired
	private PatientRepository patientRepository;
	@Autowired
	private MedicalRecordRepository medicalRecordRepository;
	@Autowired
	private AppointmentRepository appointmentRepository;
	@Autowired
	private StaffRepository staffRepository;
	@Autowired
	private ClinicRoomRepository clinicRoomRepository;

	private MockMvc mvc;
	private User userA;
	private User userB;
	private Patient patientA;
	private Patient patientB;
	private Patient unlinked;
	private Long recordB;
	private Long appointmentA;
	private Long appointmentB;

	@BeforeEach
	void setUp() {
		when(jwtDecoder.decode(anyString())).thenAnswer(call -> {
			String raw = call.getArgument(0);
			if (raw.equals("token-hong")) throw new BadJwtException("invalid");
			String token = new String(Base64.getUrlDecoder().decode(raw), StandardCharsets.UTF_8);
			String email = token.substring(0, token.indexOf('|'));
			List<String> roles = Arrays.asList(token.substring(token.indexOf('|') + 1).split(","));
			return Jwt.withTokenValue(token).header("alg", "none").claim("email", email).claim("preferred_username", email)
					.claim("realm_access", Map.of("roles", roles)).claim("permissions", List.of()).build();
		});
		mvc = MockMvcBuilders.webAppContextSetup(context)
				.addFilters(context.getBean("springSecurityFilterChain", Filter.class)).build();

		userA = user("truycap_a");
		userB = user("truycap_b");
		user("truycap_moi");
		for (String role : List.of("receptionist", "doctor", "nurse", "technician", "pharmacist", "cashier", "manager", "admin")) {
			user("truycap_" + role);
		}
		patientA = patient("A", userA.getId(), "0399000001");
		patientB = patient("B", userB.getId(), "0399000002");
		unlinked = patient("C", null, "0399000003");

		MedicalRecord record = new MedicalRecord();
		record.setRecordCode("BA-TRUYCAP-B");
		record.setPatientId(patientB.getId());
		record.setDoctorId(staffRepository.findAll().get(0).getId());
		record.setRoomId(clinicRoomRepository.findAll().get(0).getId());
		record.setChiefComplaint("test");
		recordB = medicalRecordRepository.saveAndFlush(record).getId();
		appointmentA = appointment("A", patientA);
		appointmentB = appointment("B", patientB);
	}

	private User user(String name) {
		User user = new User();
		user.setUsername(name);
		user.setEmail(name + "@testclinic.vn");
		user.setPasswordHash("x");
		user.setIsActive(true);
		user.setRoles(new HashSet<>(Set.of(roleRepository.findByCode("patient").orElseThrow())));
		return userRepository.saveAndFlush(user);
	}

	private Patient patient(String suffix, Long userId, String phone) {
		Patient patient = new Patient();
		patient.setPatientCode("BN-TRUYCAP-" + suffix);
		patient.setFullName("Benh Nhan " + suffix);
		patient.setGender("MALE");
		patient.setDateOfBirth(LocalDate.of(1990, 1, 1));
		patient.setPhone(phone);
		patient.setIsActive(true);
		patient.setUserId(userId);
		return patientRepository.saveAndFlush(patient);
	}

	private Long appointment(String suffix, Patient patient) {
		Appointment appointment = new Appointment();
		appointment.setAppointmentCode("LH-TRUYCAP-" + suffix);
		appointment.setPatientId(patient.getId());
		appointment.setAppointmentDate(LocalDate.now().plusDays(5));
		appointment.setAppointmentTime(LocalTime.of(9, 0));
		appointment.setStatus("PENDING");
		return appointmentRepository.saveAndFlush(appointment).getId();
	}

	private static String staff(String role) {
		return "truycap_" + role + "@testclinic.vn|" + role;
	}

	private MvcResult call(String method, String url, String token, String body) throws Exception {
		var builder = request(HttpMethod.valueOf(method), url);
		if (token != null) builder.header("Authorization", "Bearer " + (token.contains("|")
				? Base64.getUrlEncoder().encodeToString(token.getBytes(StandardCharsets.UTF_8)) : token));
		if (body != null) builder.contentType(MediaType.APPLICATION_JSON).content(body);
		return mvc.perform(builder).andReturn();
	}

	private void expect(int status, String method, String url, String token) throws Exception {
		expect(status, method, url, token, null);
	}

	private void expect(int status, String method, String url, String token, String body) throws Exception {
		MvcResult result = call(method, url, token, body);
		String text = result.getResponse().getContentAsString(StandardCharsets.UTF_8);
		assertEquals(status, result.getResponse().getStatus(), method + " " + url + " [" + token + "] -> " + text);
		if (status == 401 || status == 403) assertTrue(text.contains("\"message\""), "Thieu thong bao loi: " + url);
	}

	private String text(String url, String token) throws Exception {
		MvcResult result = call("GET", url, token, null);
		assertEquals(200, result.getResponse().getStatus(), url);
		return result.getResponse().getContentAsString(StandardCharsets.UTF_8);
	}

	@Test
	void anonymousCannotReadPrivateDataEvenWithRealUserId() throws Exception {
		Long b = patientB.getId();
		for (String url : List.of("/api/patients/" + b + "?requesterId=" + userB.getId(), "/api/patients/search", "/api/patients/profile/me?userId=" + userB.getId(),
				"/api/patients/" + b + "/medical-records", "/api/medical-records", "/api/medical-records/" + recordB, "/api/medical-records/patient/" + b,
				"/api/medical-examination/history/patient/" + b, "/api/medical-examination/records/" + recordB, "/api/medical-examination/lab-orders",
				"/api/pharmacy/prescriptions", "/api/pharmacy/prescriptions/patient/" + b, "/api/billing/invoices", "/api/billing/invoices/patient/" + b,
				"/api/appointments?userId=" + userB.getId(), "/api/appointments/" + appointmentB, "/api/appointments/patient/" + b,
				"/api/queue/overview", "/api/reports/revenue", "/api/staff", "/api/staff/me?userId=" + userB.getId(), "/api/attendance/all", "/api/schedules")) {
			expect(401, "GET", url, null);
		}
		expect(401, "PUT", "/api/appointments/" + appointmentB + "/cancel?userId=" + userB.getId(), null);
		expect(401, "POST", "/api/patients", null, "{}");
		expect(401, "GET", "/api/patients/search", "token-hong");
		// Khach van xem duoc lich trong va danh muc
		for (String url : List.of("/api/departments", "/api/rooms", "/api/appointments/departments", "/api/appointments/last-slot",
				"/api/appointments/doctors", "/api/queue/public-board", "/api/medical-examination/services")) {
			expect(200, "GET", url, null);
		}
	}

	@Test
	void patientReadsOnlyOwnData() throws Exception {
		Long b = patientB.getId();
		// Gui kem userId cua B van khong xem duoc ho so cua B
		for (String url : List.of("/api/patients/" + b + "?requesterId=" + userB.getId(), "/api/patients/" + b + "/medical-records?requesterId=" + userB.getId(),
				"/api/patients/search?requesterId=2", "/api/medical-records", "/api/medical-records/" + recordB, "/api/medical-records/patient/" + b,
				"/api/medical-examination/history/patient/" + b, "/api/medical-examination/vital-signs/patient/" + b, "/api/medical-examination/vital-signs/history/" + b,
				"/api/medical-examination/lab-orders/patient/" + b, "/api/medical-examination/records/" + recordB,
				"/api/pharmacy/prescriptions/patient/" + b, "/api/pharmacy/prescriptions", "/api/billing/invoices/patient/" + b, "/api/billing/invoices",
				"/api/appointments/" + appointmentB, "/api/appointments/" + appointmentB + "/reminders", "/api/appointments/patient/" + b,
				"/api/queue/overview", "/api/reports/revenue", "/api/staff", "/api/staff/me?userId=2")) {
			expect(403, "GET", url, PATIENT_A);
		}
		for (String action : List.of("cancel", "reschedule", "confirm", "no-show")) {
			expect(403, "PUT", "/api/appointments/" + appointmentB + "/" + action + "?userId=" + userB.getId(), PATIENT_A, "{}");
		}
		expect(403, "PUT", "/api/patients/" + b + "?requesterId=" + userB.getId(), PATIENT_A, "{}");
		assertEquals("PENDING", appointmentRepository.findById(appointmentB).orElseThrow().getStatus());

		assertTrue(text("/api/patients/profile/me?userId=" + userB.getId(), PATIENT_A).contains("BN-TRUYCAP-A"));
		String list = text("/api/appointments?patientId=" + b + "&userId=" + userB.getId(), PATIENT_A);
		assertTrue(list.contains("LH-TRUYCAP-A") && !list.contains("LH-TRUYCAP-B"));
	}

	@Test
	void patientStillUsesOwnData() throws Exception {
		Long b = patientB.getId();
		for (String url : List.of("/api/patients/" + b, "/api/patients/" + b + "/medical-records", "/api/medical-records/patient/" + b,
				"/api/medical-records/patient/" + userB.getId(), "/api/medical-records/" + recordB, "/api/medical-examination/history/patient/" + b,
				"/api/medical-examination/lab-orders/patient/" + b, "/api/pharmacy/prescriptions/patient/" + b, "/api/billing/invoices/patient/" + b,
				"/api/appointments/" + appointmentB, "/api/appointments/patient/" + userB.getId())) {
			expect(200, "GET", url, PATIENT_B);
		}
		assertTrue(text("/api/medical-records/patient/" + userB.getId(), PATIENT_B).contains("BA-TRUYCAP-B"));
		expect(200, "PUT", "/api/appointments/" + appointmentA + "/cancel", PATIENT_A, "{\"reason\":\"ban\"}");
		assertEquals("CANCELLED", appointmentRepository.findById(appointmentA).orElseThrow().getStatus());
		expect(403, "PUT", "/api/appointments/" + appointmentB + "/confirm", PATIENT_B, "{}");

		// Tai khoan Google moi, chua co ho so
		assertTrue(text("/api/patients/profile/me", GOOGLE_NEW).contains("\"exists\":false"));
		assertEquals("[]", text("/api/appointments", GOOGLE_NEW));
	}

	@Test
	void staffAccessFollowsRole() throws Exception {
		Map<String, Set<String>> allowed = Map.of(
				"/api/patients/search", Set.of("receptionist", "doctor", "nurse", "technician", "pharmacist", "cashier", "manager", "admin"),
				"/api/medical-examination/lab-orders", Set.of("doctor", "nurse", "technician", "manager", "admin"),
				"/api/pharmacy/medicines", Set.of("doctor", "nurse", "technician", "pharmacist", "manager", "admin"),
				"/api/pharmacy/batches", Set.of("pharmacist", "manager", "admin"),
				"/api/billing/invoices", Set.of("cashier", "manager", "admin"),
				"/api/reports/realtime-dashboard", Set.of("doctor", "pharmacist", "manager", "admin"),
				"/api/queue/overview", Set.of("receptionist", "doctor", "nurse", "technician", "cashier", "manager", "admin"),
				"/api/attendance/all", Set.of("manager", "admin"),
				"/api/appointments", Set.of("receptionist", "doctor", "nurse", "technician", "pharmacist", "cashier", "manager", "admin"));
		for (String role : List.of("receptionist", "doctor", "nurse", "technician", "pharmacist", "cashier", "manager", "admin")) {
			for (var entry : allowed.entrySet()) {
				expect(entry.getValue().contains(role) ? 200 : 403, "GET", entry.getKey(), staff(role));
			}
			expect(200, "GET", "/api/patients/" + patientB.getId(), staff(role));
		}
		expect(200, "PUT", "/api/appointments/" + appointmentB + "/confirm", staff("receptionist"), "{}");
		expect(403, "PUT", "/api/appointments/" + appointmentB + "/cancel", staff("pharmacist"), "{}");
		// Nhan vien da bi khoa: token con han van bi chan
		User cashier = userRepository.findByUsername("truycap_cashier").orElseThrow();
		cashier.setIsActive(false);
		userRepository.saveAndFlush(cashier);
		expect(403, "GET", "/api/billing/invoices", staff("cashier"));
		expect(403, "GET", "/api/patients/search", staff("cashier"));
	}

	@Test
	void patientCannotClaimAnotherProfile() throws Exception {
		String slot = "\"appointmentDate\":\"" + LocalDate.now().plusDays(7) + "\",\"appointmentTime\":\"09:00:00\",\"symptomsSummary\":\"x\"";
		// Dat lich bang so dien thoai cua ho so co san khong duoc tu noi ho so do vao tai khoan
		expect(400, "POST", "/api/appointments", GOOGLE_NEW, "{\"fullName\":\"X\",\"phone\":\"0399000003\"," + slot + "}");
		assertNull(patientRepository.findById(unlinked.getId()).orElseThrow().getUserId());
		expect(403, "POST", "/api/appointments", PATIENT_A, "{\"patientId\":" + patientB.getId() + "," + slot + "}");

		// userId trong noi dung gui len bi bo qua: ho so thuoc ve nguoi dang dang nhap
		String profile = "{\"fullName\":\"Nguyen Moi\",\"gender\":\"MALE\",\"dateOfBirth\":\"1990-01-01\",\"phone\":\"0399000004\",\"userId\":2}";
		expect(201, "POST", "/api/patients?requesterId=2", GOOGLE_NEW, profile);
		Long newUserId = userRepository.findByUsername("truycap_moi").orElseThrow().getId();
		assertEquals(newUserId, patientRepository.findByPhone("0399000004").orElseThrow().getUserId());
		expect(400, "POST", "/api/patients", GOOGLE_NEW, profile.replace("0399000004", "0399000005"));
	}

	@Test
	void loginSyncUsesTokenNotRequestBody() throws Exception {
		String forged = "{\"username\":\"truycap_b\",\"email\":\"truycap_a@testclinic.vn\",\"roles\":[\"admin\"],\"permissions\":[\"USER_LOCK\"]}";
		expect(401, "POST", "/api/auth/sync-keycloak", null, forged);
		MvcResult result = call("POST", "/api/auth/sync-keycloak", PATIENT_A, forged);
		assertEquals(200, result.getResponse().getStatus());
		assertFalse(result.getResponse().getContentAsString().contains("admin"));
		assertEquals("truycap_b@testclinic.vn", userRepository.findById(userB.getId()).orElseThrow().getEmail());
		assertEquals(List.of("patient"), userRepository.findById(userA.getId()).orElseThrow().getRoles().stream().map(r -> r.getCode()).toList());

		// Lan dau dang nhap: tao tai khoan benh nhan; tai khoan bi khoa van bi tu choi
		expect(200, "POST", "/api/auth/sync-keycloak", "truycap_landau@testclinic.vn|offline_access");
		assertTrue(userRepository.findFirstByEmailIgnoreCase("truycap_landau@testclinic.vn").isPresent());
		userA.setIsActive(false);
		userRepository.saveAndFlush(userA);
		expect(403, "POST", "/api/auth/sync-keycloak", PATIENT_A);
		expect(403, "GET", "/api/patients/profile/me", PATIENT_A);
		expect(200, "POST", "/api/auth/logout", null);
	}

	@Test
	void legacyAuthEndpointsAreGone() throws Exception {
		String body = "{\"username\":\"truycap_a\",\"password\":\"x\",\"emailOrPhone\":\"truycap_a@testclinic.vn\"}";
		for (String path : List.of("login", "register", "forgot-password", "reset-password", "change-password")) {
			expect(401, "POST", "/api/auth/" + path, null, body);
			MvcResult result = call("POST", "/api/auth/" + path, PATIENT_A, body);
			assertTrue(result.getResponse().getStatus() >= 400, path);
			assertFalse(result.getResponse().getContentAsString().contains("resetToken"));
		}
	}

	@Test
	void adminApisAreBlockedAtFilter() throws Exception {
		for (String path : List.of("/api/admin/accounts", "/api/admin/roles-permissions/roles", "/api/admin/access-logs/medical-records")) {
			expect(401, "GET", path, null);
			expect(403, "GET", path + "?requesterId=1", PATIENT_A);
			expect(403, "GET", path, "truycap_doctor@testclinic.vn|doctor");
		}
		expect(401, "POST", "/api/admin/access-logs/medical-records", null, "{}");
		expect(403, "POST", "/api/admin/access-logs/medical-records", PATIENT_A, "{}");
		expect(200, "GET", "/api/admin/accounts", "truycap_admin@testclinic.vn|admin");
		expect(200, "GET", "/api/admin/accounts", "truycap_manager@testclinic.vn|manager");
	}

	@Test
	void websiteRequestsArePublicToSendAndStaffOnlyToRead() throws Exception {
		String valid = "{\"requestType\":\"CONTACT\",\"fullName\":\"Khach Thu\",\"phone\":\"0912345678\",\"message\":\"Can tu van\"}";
		expect(200, "POST", "/api/public/contact-requests", null, valid);
		expect(200, "POST", "/api/public/contact-requests", PATIENT_A, valid);
		// So dien thoai sai, thieu noi dung, dat lich thieu ngay kham
		expect(400, "POST", "/api/public/contact-requests", null, "{\"fullName\":\"Khach Thu\",\"phone\":\"abc\",\"message\":\"x\"}");
		expect(400, "POST", "/api/public/contact-requests", null, "{\"fullName\":\"Khach Thu\",\"phone\":\"0912345678\"}");
		expect(400, "POST", "/api/public/contact-requests", null, "{\"requestType\":\"BOOKING\",\"fullName\":\"Khach Thu\",\"phone\":\"0912345678\"}");

		expect(401, "GET", "/api/contact-requests", null);
		expect(403, "GET", "/api/contact-requests", PATIENT_A);
		expect(403, "GET", "/api/contact-requests/new-count", "truycap_doctor@testclinic.vn|doctor");
		expect(403, "PUT", "/api/contact-requests/1", PATIENT_A, "{\"status\":\"DONE\"}");
		expect(200, "GET", "/api/contact-requests", "truycap_admin@testclinic.vn|admin");
		expect(200, "GET", "/api/contact-requests/new-count", "truycap_manager@testclinic.vn|manager");
	}
}
