package com.clinic.clinic_management.service;

import com.clinic.clinic_management.dto.StaffSchedulingDtos.*;
import com.clinic.clinic_management.entity.*;
import com.clinic.clinic_management.repository.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.*;
import java.util.stream.Collectors;

@Service
public class StaffSchedulingService {

    @Autowired
    private StaffRepository staffRepository;

    @Autowired
    private DoctorProfileRepository doctorProfileRepository;

    @Autowired
    private DepartmentRepository departmentRepository;

    @Autowired
    private ClinicRoomRepository clinicRoomRepository;

    @Autowired
    private WorkShiftRepository workShiftRepository;

    @Autowired
    private StaffScheduleRepository staffScheduleRepository;

    @Autowired
    private LeaveSwapRequestRepository leaveSwapRequestRepository;

    @Autowired
    private AttendanceRepository attendanceRepository;

    @Autowired
    private AppointmentRepository appointmentRepository;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private RoleRepository roleRepository;

    @Autowired
    private AuditLogRepository auditLogRepository;

    @Autowired
    private AuthService authService;

    @Autowired
    private KeycloakAdminClient keycloakAdminClient;

    private final BCryptPasswordEncoder passwordEncoder = new BCryptPasswordEncoder();

    // =========================================================================
    // UC-NS01: Thêm hồ sơ nhân viên (Tác nhân: Quản lý)
    // =========================================================================
    @Transactional
    public StaffResponse createStaff(StaffCreateRequest req, Long actorUserId, String ipAddress) {
        authService.validateAdminOrManager(actorUserId);
        return saveNewStaff(req, actorUserId, ipAddress);
    }

    /**
     * Vai trò nội bộ của tài khoản (ưu tiên bác sĩ), null nếu tài khoản chỉ là bệnh nhân.
     */
    static String findStaffRole(User user) {
        Set<String> codes = user.getRoles().stream()
                .map(r -> r.getCode().toLowerCase())
                .filter(code -> !"patient".equals(code))
                .collect(Collectors.toCollection(TreeSet::new));
        if (codes.contains("doctor")) return "doctor";
        return codes.stream().findFirst().orElse(null);
    }

    /**
     * Nhân viên tự bổ sung hồ sơ khi tài khoản được tạo trước đó chưa có hồ sơ.
     * Chỉ nhận các thông tin cá nhân; khoa, trạng thái, học vị vẫn do quản lý cập nhật.
     */
    @Transactional
    public StaffResponse createOwnStaffProfile(User user, StaffUpdateRequest req, String ipAddress) {
        String roleCode = findStaffRole(user);
        if (roleCode == null) {
            throw new SecurityException("Chức năng này chỉ dành cho nhân viên phòng khám.");
        }
        if ("doctor".equals(roleCode)) {
            throw new IllegalArgumentException("Hồ sơ bác sĩ cần có khoa và chuyên môn. Vui lòng liên hệ quản trị viên để được tạo hồ sơ.");
        }
        String phone = req.phone != null && !req.phone.isBlank() ? req.phone.trim() : null;
        if (phone != null && !phone.equals(user.getPhone())) {
            if (userRepository.existsByPhone(phone)) {
                throw new IllegalArgumentException("Số điện thoại '" + phone + "' đã được sử dụng.");
            }
            user.setPhone(phone);
            userRepository.save(user);
        }
        StaffCreateRequest staff = new StaffCreateRequest();
        staff.userId = user.getId();
        staff.roleCode = roleCode;
        staff.fullName = req.fullName;
        staff.gender = req.gender;
        staff.dateOfBirth = req.dateOfBirth;
        staff.idCardNumber = req.idCardNumber;
        staff.address = req.address;
        return saveNewStaff(staff, user.getId(), ipAddress);
    }

    /** Không kiểm tra quyền: nơi gọi phải kiểm tra trước */
    StaffResponse saveNewStaff(StaffCreateRequest req, Long actorUserId, String ipAddress) {
        if (req.fullName == null || req.fullName.trim().isEmpty()) {
            throw new IllegalArgumentException("Họ tên nhân viên không được để trống.");
        }
        if (req.gender == null || req.gender.trim().isEmpty()) {
            throw new IllegalArgumentException("Giới tính không được để trống.");
        }

        Long targetUserId = req.userId;

        // Nếu chưa có userId nhưng có username & password thì tự tạo user mới
        if (targetUserId == null) {
            if (req.username == null || req.username.trim().isEmpty()) {
                throw new IllegalArgumentException("Vui lòng cung cấp tài khoản người dùng hoặc tên đăng nhập mới cho nhân viên.");
            }
            if (userRepository.existsByUsername(req.username.trim())) {
                throw new IllegalArgumentException("Tên đăng nhập '" + req.username + "' đã tồn tại trong hệ thống.");
            }

            String email = AccountEmailValidator.normalize(req.email);
            if (userRepository.findFirstByEmailIgnoreCase(email).isPresent()) {
                throw new IllegalArgumentException("Email '" + email + "' đã được sử dụng.");
            }

            User newUser = new User();
            newUser.setUsername(req.username.trim());
            String rawPassword = (req.password != null && !req.password.trim().isEmpty()) ? req.password.trim() : "123456";
            newUser.setPasswordHash(passwordEncoder.encode(rawPassword));
            newUser.setEmail(email);
            newUser.setPhone(req.phone != null && !req.phone.isBlank() ? req.phone.trim() : null);
            newUser.setIsActive(true);
            newUser.setIsVerified(true);
            newUser.setCreatedAt(LocalDateTime.now());
            newUser.setUpdatedAt(LocalDateTime.now());

            String roleCode = req.roleCode != null ? req.roleCode.trim().toLowerCase() : "nurse";
            roleRepository.findByCode(roleCode).ifPresent(r -> newUser.getRoles().add(r));

            User savedUser = userRepository.save(newUser);
            targetUserId = savedUser.getId();

            // Tạo luôn trên Keycloak; bước nào phía sau lỗi thì cả hai bên đều được hoàn tác
            keycloakAdminClient.createUser(savedUser.getUsername(), savedUser.getEmail(), req.fullName, rawPassword,
                    savedUser.getRoles().stream().map(Role::getCode).collect(Collectors.toList()));
        } else {
            // Kiểm tra user có tồn tại và đã liên kết với staff khác chưa
            if (!userRepository.existsById(targetUserId)) {
                throw new IllegalArgumentException("Tài khoản người dùng liên kết không tồn tại.");
            }
            if (staffRepository.existsByUserId(targetUserId)) {
                throw new IllegalArgumentException("Tài khoản này đã được gán hồ sơ nhân viên y tế.");
            }
        }

        // Tạo mã nhân viên tự động nếu chưa có
        String staffCode = req.staffCode != null ? req.staffCode.trim() : "";
        if (staffCode.isEmpty()) {
            String prefix = "NV";
            if ("doctor".equalsIgnoreCase(req.roleCode)) prefix = "BS";
            else if ("nurse".equalsIgnoreCase(req.roleCode)) prefix = "DD";
            else if ("receptionist".equalsIgnoreCase(req.roleCode)) prefix = "LT";
            else if ("technician".equalsIgnoreCase(req.roleCode)) prefix = "KTV";
            else if ("pharmacist".equalsIgnoreCase(req.roleCode)) prefix = "DS";
            else if ("cashier".equalsIgnoreCase(req.roleCode)) prefix = "TN";
            staffCode = prefix + String.format("%04d", System.currentTimeMillis() % 10000);
        }

        if (staffRepository.existsByStaffCode(staffCode)) {
            staffCode = staffCode + "_" + (System.currentTimeMillis() % 1000);
        }

        if (req.idCardNumber != null && !req.idCardNumber.trim().isEmpty()) {
            if (staffRepository.existsByIdCardNumber(req.idCardNumber.trim())) {
                throw new IllegalArgumentException("Số CMND/CCCD '" + req.idCardNumber + "' đã tồn tại trên hồ sơ nhân sự khác.");
            }
        }

        Staff staff = new Staff();
        staff.setUserId(targetUserId);
        staff.setDepartmentId(req.departmentId);
        staff.setStaffCode(staffCode);
        staff.setFullName(req.fullName.trim());
        staff.setGender(req.gender.toUpperCase());
        staff.setDateOfBirth(req.dateOfBirth);
        staff.setIdCardNumber(req.idCardNumber != null && !req.idCardNumber.isBlank() ? req.idCardNumber.trim() : null);
        staff.setAddress(req.address != null ? req.address.trim() : null);
        staff.setQualification(req.qualification != null ? req.qualification.trim() : null);
        staff.setHireDate(req.hireDate != null ? req.hireDate : LocalDate.now());
        staff.setStatus(req.status != null ? req.status.toUpperCase() : "ACTIVE");

        Staff savedStaff = staffRepository.save(staff);

        // Nếu có thông tin bác sĩ hoặc vai trò là doctor
        if (req.specialty != null || req.licenseNumber != null || "doctor".equalsIgnoreCase(req.roleCode)) {
            DoctorProfile doc = new DoctorProfile();
            doc.setStaffId(savedStaff.getId());
            // Số CCHN là duy nhất nên để trống phải lưu null, không lưu chuỗi rỗng
            String licenseNumber = req.licenseNumber != null && !req.licenseNumber.isBlank() ? req.licenseNumber.trim() : null;
            if (licenseNumber != null && doctorProfileRepository.existsByLicenseNumber(licenseNumber)) {
                throw new IllegalArgumentException("Số CCHN '" + licenseNumber + "' đã thuộc về bác sĩ khác.");
            }
            doc.setLicenseNumber(licenseNumber);
            doc.setSpecialty(req.specialty != null && !req.specialty.isBlank() ? req.specialty.trim() : "Đa khoa tổng quát");
            if (req.consultationFee != null) doc.setConsultationFee(req.consultationFee);
            doc.setBiography(req.biography);
            doc.setYearsOfExperience(req.yearsOfExperience != null ? req.yearsOfExperience : 0);
            doctorProfileRepository.save(doc);
        }

        auditLogRepository.save(new AuditLog(actorUserId, "CREATE_STAFF", "staff", String.valueOf(savedStaff.getId()),
                "{\"staffCode\":\"" + savedStaff.getStaffCode() + "\",\"fullName\":\"" + savedStaff.getFullName() + "\"}", ipAddress));

        return toStaffResponse(savedStaff);
    }

    // =========================================================================
    // UC-NS02: Cập nhật / cho nghỉ việc nhân viên (Tác nhân: Quản lý)
    // =========================================================================
    @Transactional
    public StaffResponse updateStaff(Long staffId, StaffUpdateRequest req, Long actorUserId, String ipAddress) {
        Staff staff = staffRepository.findById(staffId)
                .orElseThrow(() -> new IllegalArgumentException("Không tìm thấy hồ sơ nhân viên với mã ID: " + staffId));

        boolean isSelf = actorUserId != null && staff.getUserId() != null && actorUserId.equals(staff.getUserId());
        if (!isSelf) {
            authService.validateAdminOrManager(actorUserId);
        }

        if (req.fullName != null && !req.fullName.trim().isEmpty()) {
            staff.setFullName(req.fullName.trim());
        }
        if (req.gender != null) {
            staff.setGender(req.gender.toUpperCase());
        }
        if (req.dateOfBirth != null) {
            staff.setDateOfBirth(req.dateOfBirth);
        }
        if (req.idCardNumber != null && !req.idCardNumber.trim().isEmpty()) {
            if (!req.idCardNumber.trim().equals(staff.getIdCardNumber()) && staffRepository.existsByIdCardNumber(req.idCardNumber.trim())) {
                throw new IllegalArgumentException("Số CMND/CCCD '" + req.idCardNumber + "' đã được sử dụng bởi nhân sự khác.");
            }
            staff.setIdCardNumber(req.idCardNumber.trim());
        }
        if (req.address != null) {
            staff.setAddress(req.address.trim());
        }
        if (req.qualification != null) {
            staff.setQualification(req.qualification.trim());
        }
        if (!isSelf && req.hireDate != null) {
            staff.setHireDate(req.hireDate);
        }
        if (!isSelf && req.departmentId != null) {
            staff.setDepartmentId(req.departmentId);
        }
        if (!isSelf && req.status != null) {
            staff.setStatus(req.status.toUpperCase());
        }

        Staff savedStaff = staffRepository.save(staff);

        // Cập nhật thông tin tài khoản liên kết (email/phone)
        if (staff.getUserId() != null) {
            userRepository.findById(staff.getUserId()).ifPresent(u -> {
                if (req.phone != null) u.setPhone(req.phone.trim());
                // Để trống thì giữ email cũ vì email là khóa ghép với tài khoản Keycloak/Google
                if (req.email != null && !req.email.isBlank() && !req.email.trim().equalsIgnoreCase(u.getEmail())) {
                    String email = AccountEmailValidator.normalize(req.email);
                    if (userRepository.findFirstByEmailIgnoreCase(email).isPresent()) {
                        throw new IllegalArgumentException("Email '" + email + "' đã được sử dụng.");
                    }
                    u.setEmail(email);
                }
                userRepository.save(u);
            });
        }

        // Cập nhật thông tin bác sĩ nếu có
        if (req.specialty != null || req.licenseNumber != null || req.consultationFee != null || req.biography != null || req.yearsOfExperience != null) {
            DoctorProfile doc = doctorProfileRepository.findByStaffId(staffId).orElseGet(() -> {
                DoctorProfile newDoc = new DoctorProfile();
                newDoc.setStaffId(staffId);
                return newDoc;
            });
            if (req.specialty != null) doc.setSpecialty(req.specialty.trim());
            if (req.licenseNumber != null) doc.setLicenseNumber(req.licenseNumber.trim());
            if (req.consultationFee != null) doc.setConsultationFee(req.consultationFee);
            if (req.biography != null) doc.setBiography(req.biography);
            if (req.yearsOfExperience != null) doc.setYearsOfExperience(req.yearsOfExperience);
            doctorProfileRepository.save(doc);
        }

        auditLogRepository.save(new AuditLog(actorUserId, "UPDATE_STAFF", "staff", String.valueOf(savedStaff.getId()),
                "{\"staffCode\":\"" + savedStaff.getStaffCode() + "\",\"status\":\"" + savedStaff.getStatus() + "\"}", ipAddress));

        return toStaffResponse(savedStaff);
    }

    @Transactional
    public StaffResponse changeStaffStatus(Long staffId, StaffStatusRequest req, Long actorUserId, String ipAddress) {
        authService.validateAdminOrManager(actorUserId);

        Staff staff = staffRepository.findById(staffId)
                .orElseThrow(() -> new IllegalArgumentException("Không tìm thấy hồ sơ nhân viên với mã ID: " + staffId));

        String newStatus = req.status != null ? req.status.trim().toUpperCase() : "RESIGNED";
        staff.setStatus(newStatus);
        Staff saved = staffRepository.save(staff);

        // Nếu cho nghỉ việc, có thể khóa tài khoản người dùng
        if ("RESIGNED".equalsIgnoreCase(newStatus) && staff.getUserId() != null) {
            userRepository.findById(staff.getUserId()).ifPresent(u -> {
                u.setIsActive(false);
                userRepository.save(u);
            });
        } else if ("ACTIVE".equalsIgnoreCase(newStatus) && staff.getUserId() != null) {
            userRepository.findById(staff.getUserId()).ifPresent(u -> {
                u.setIsActive(true);
                userRepository.save(u);
            });
        }

        auditLogRepository.save(new AuditLog(actorUserId, "CHANGE_STAFF_STATUS", "staff", String.valueOf(saved.getId()),
                "{\"newStatus\":\"" + newStatus + "\",\"reason\":\"" + (req.reason != null ? req.reason : "") + "\"}", ipAddress));

        return toStaffResponse(saved);
    }

    public List<StaffResponse> getAllStaff(String search, String status, Long departmentId) {
        List<Staff> list = staffRepository.findAll();
        return list.stream()
                .filter(s -> {
                    if (status != null && !status.isEmpty() && !"ALL".equalsIgnoreCase(status)) {
                        if (!status.equalsIgnoreCase(s.getStatus())) return false;
                    }
                    if (departmentId != null && departmentId > 0) {
                        if (s.getDepartmentId() == null || !s.getDepartmentId().equals(departmentId)) return false;
                    }
                    if (search != null && !search.trim().isEmpty()) {
                        String kw = search.trim().toLowerCase();
                        boolean matchName = s.getFullName() != null && s.getFullName().toLowerCase().contains(kw);
                        boolean matchCode = s.getStaffCode() != null && s.getStaffCode().toLowerCase().contains(kw);
                        boolean matchIdCard = s.getIdCardNumber() != null && s.getIdCardNumber().toLowerCase().contains(kw);
                        return matchName || matchCode || matchIdCard;
                    }
                    return true;
                })
                .map(this::toStaffResponse)
                .collect(Collectors.toList());
    }

    public StaffResponse getStaffById(Long staffId) {
        Staff staff = staffRepository.findById(staffId)
                .orElseThrow(() -> new IllegalArgumentException("Không tìm thấy nhân viên với ID: " + staffId));
        return toStaffResponse(staff);
    }

    public Optional<Staff> getStaffByUserId(Long userId) {
        return staffRepository.findByUserId(userId);
    }

    private StaffResponse toStaffResponse(Staff s) {
        StaffResponse res = new StaffResponse();
        res.id = s.getId();
        res.userId = s.getUserId();
        res.staffCode = s.getStaffCode();
        res.fullName = s.getFullName();
        res.gender = s.getGender();
        res.dateOfBirth = s.getDateOfBirth();
        res.idCardNumber = s.getIdCardNumber();
        res.address = s.getAddress();
        res.qualification = s.getQualification();
        res.hireDate = s.getHireDate();
        res.status = s.getStatus();
        res.departmentId = s.getDepartmentId();
        res.createdAt = s.getCreatedAt();

        if (s.getDepartmentId() != null) {
            departmentRepository.findById(s.getDepartmentId()).ifPresent(d -> res.departmentName = d.getName());
        }

        if (s.getUserId() != null) {
            userRepository.findById(s.getUserId()).ifPresent(u -> {
                res.username = u.getUsername();
                res.email = u.getEmail();
                res.phone = u.getPhone();
                if (u.getRoles() != null && !u.getRoles().isEmpty()) {
                    String staffRole = findStaffRole(u);
                    Role firstRole = u.getRoles().stream()
                            .filter(r -> r.getCode().equalsIgnoreCase(staffRole)).findFirst()
                            .orElseGet(() -> u.getRoles().iterator().next());
                    res.roleCode = firstRole.getCode();
                    res.roleName = firstRole.getName();
                }
            });
        }

        doctorProfileRepository.findByStaffId(s.getId()).ifPresent(d -> {
            res.licenseNumber = d.getLicenseNumber();
            res.specialty = d.getSpecialty();
            res.consultationFee = d.getConsultationFee();
            res.biography = d.getBiography();
            res.yearsOfExperience = d.getYearsOfExperience();
        });

        return res;
    }

    // =========================================================================
    // UC-NS03: Quản lý chuyên khoa và phòng khám (Tác nhân: Quản lý)
    // =========================================================================
    public List<DepartmentResponse> getAllDepartments() {
        List<Department> departments = departmentRepository.findAllByOrderByCreatedAtDesc();
        List<ClinicRoom> rooms = clinicRoomRepository.findAll();
        List<Staff> staffList = staffRepository.findAll();

        return departments.stream().map(d -> {
            DepartmentResponse res = new DepartmentResponse();
            res.id = d.getId();
            res.code = d.getCode();
            res.name = d.getName();
            res.description = d.getDescription();
            res.location = d.getLocation();
            res.isActive = d.getIsActive();
            res.createdAt = d.getCreatedAt();
            res.roomCount = (int) rooms.stream().filter(r -> d.getId().equals(r.getDepartmentId())).count();
            res.staffCount = (int) staffList.stream().filter(s -> d.getId().equals(s.getDepartmentId())).count();
            return res;
        }).collect(Collectors.toList());
    }

    @Transactional
    public DepartmentResponse createDepartment(DepartmentRequest req, Long actorUserId, String ipAddress) {
        authService.validateAdminOrManager(actorUserId);

        if (req.name == null || req.name.trim().isEmpty()) {
            throw new IllegalArgumentException("Tên chuyên khoa/phòng ban không được để trống.");
        }
        if (req.code == null || req.code.trim().isEmpty()) {
            throw new IllegalArgumentException("Mã chuyên khoa không được để trống.");
        }
        if (departmentRepository.existsByCode(req.code.trim().toUpperCase())) {
            throw new IllegalArgumentException("Mã chuyên khoa '" + req.code + "' đã tồn tại.");
        }

        Department d = new Department();
        d.setCode(req.code.trim().toUpperCase());
        d.setName(req.name.trim());
        d.setDescription(req.description);
        d.setLocation(req.location);
        d.setIsActive(req.isActive != null ? req.isActive : true);

        Department saved = departmentRepository.save(d);

        auditLogRepository.save(new AuditLog(actorUserId, "CREATE_DEPARTMENT", "departments", String.valueOf(saved.getId()),
                "{\"code\":\"" + saved.getCode() + "\",\"name\":\"" + saved.getName() + "\"}", ipAddress));

        DepartmentResponse res = new DepartmentResponse();
        res.id = saved.getId();
        res.code = saved.getCode();
        res.name = saved.getName();
        res.description = saved.getDescription();
        res.location = saved.getLocation();
        res.isActive = saved.getIsActive();
        res.createdAt = saved.getCreatedAt();
        return res;
    }

    @Transactional
    public DepartmentResponse updateDepartment(Long id, DepartmentRequest req, Long actorUserId, String ipAddress) {
        authService.validateAdminOrManager(actorUserId);

        Department d = departmentRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Không tìm thấy chuyên khoa với ID: " + id));

        if (req.name != null && !req.name.trim().isEmpty()) d.setName(req.name.trim());
        if (req.description != null) d.setDescription(req.description);
        if (req.location != null) d.setLocation(req.location);
        if (req.isActive != null) d.setIsActive(req.isActive);

        Department saved = departmentRepository.save(d);

        auditLogRepository.save(new AuditLog(actorUserId, "UPDATE_DEPARTMENT", "departments", String.valueOf(saved.getId()),
                "{\"name\":\"" + saved.getName() + "\"}", ipAddress));

        DepartmentResponse res = new DepartmentResponse();
        res.id = saved.getId();
        res.code = saved.getCode();
        res.name = saved.getName();
        res.description = saved.getDescription();
        res.location = saved.getLocation();
        res.isActive = saved.getIsActive();
        res.createdAt = saved.getCreatedAt();
        return res;
    }

    @Transactional
    public DepartmentResponse toggleDepartmentStatus(Long id, Long actorUserId, String ipAddress) {
        authService.validateAdminOrManager(actorUserId);

        Department d = departmentRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Không tìm thấy chuyên khoa với ID: " + id));

        d.setIsActive(!Boolean.TRUE.equals(d.getIsActive()));
        Department saved = departmentRepository.save(d);

        auditLogRepository.save(new AuditLog(actorUserId, "TOGGLE_DEPARTMENT_STATUS", "departments", String.valueOf(saved.getId()),
                "{\"isActive\":" + saved.getIsActive() + "}", ipAddress));

        DepartmentResponse res = new DepartmentResponse();
        res.id = saved.getId();
        res.code = saved.getCode();
        res.name = saved.getName();
        res.description = saved.getDescription();
        res.location = saved.getLocation();
        res.isActive = saved.getIsActive();
        res.createdAt = saved.getCreatedAt();
        return res;
    }

    // Quản lý phòng khám (Clinic Rooms)
    public List<ClinicRoomResponse> getAllRooms(Long departmentId) {
        List<ClinicRoom> rooms = (departmentId != null && departmentId > 0)
                ? clinicRoomRepository.findByDepartmentId(departmentId)
                : clinicRoomRepository.findAll();

        Map<Long, String> deptNames = departmentRepository.findAll().stream()
                .collect(Collectors.toMap(Department::getId, Department::getName, (a, b) -> a));

        return rooms.stream().map(r -> {
            ClinicRoomResponse res = new ClinicRoomResponse();
            res.id = r.getId();
            res.departmentId = r.getDepartmentId();
            res.departmentName = deptNames.getOrDefault(r.getDepartmentId(), "Chưa phân khoa");
            res.roomNumber = r.getRoomNumber();
            res.name = r.getName();
            res.roomType = r.getRoomType();
            res.isAvailable = r.getIsAvailable();
            return res;
        }).collect(Collectors.toList());
    }

    @Transactional
    public ClinicRoomResponse createRoom(ClinicRoomRequest req, Long actorUserId, String ipAddress) {
        authService.validateAdminOrManager(actorUserId);

        if (req.roomNumber == null || req.roomNumber.trim().isEmpty()) {
            throw new IllegalArgumentException("Số phòng không được để trống.");
        }
        if (req.name == null || req.name.trim().isEmpty()) {
            throw new IllegalArgumentException("Tên phòng khám không được để trống.");
        }
        if (req.departmentId == null || !departmentRepository.existsById(req.departmentId)) {
            throw new IllegalArgumentException("Vui lòng chọn chuyên khoa / phòng ban hợp lệ.");
        }
        if (clinicRoomRepository.existsByRoomNumber(req.roomNumber.trim())) {
            throw new IllegalArgumentException("Số phòng '" + req.roomNumber + "' đã tồn tại.");
        }

        ClinicRoom room = new ClinicRoom();
        room.setDepartmentId(req.departmentId);
        room.setRoomNumber(req.roomNumber.trim());
        room.setName(req.name.trim());
        room.setRoomType(req.roomType != null ? req.roomType.toUpperCase() : "EXAMINATION");
        room.setIsAvailable(req.isAvailable != null ? req.isAvailable : true);

        ClinicRoom saved = clinicRoomRepository.save(room);

        auditLogRepository.save(new AuditLog(actorUserId, "CREATE_ROOM", "clinic_rooms", String.valueOf(saved.getId()),
                "{\"roomNumber\":\"" + saved.getRoomNumber() + "\",\"name\":\"" + saved.getName() + "\"}", ipAddress));

        ClinicRoomResponse res = new ClinicRoomResponse();
        res.id = saved.getId();
        res.departmentId = saved.getDepartmentId();
        departmentRepository.findById(saved.getDepartmentId()).ifPresent(d -> res.departmentName = d.getName());
        res.roomNumber = saved.getRoomNumber();
        res.name = saved.getName();
        res.roomType = saved.getRoomType();
        res.isAvailable = saved.getIsAvailable();
        return res;
    }

    @Transactional
    public ClinicRoomResponse updateRoom(Long id, ClinicRoomRequest req, Long actorUserId, String ipAddress) {
        authService.validateAdminOrManager(actorUserId);

        ClinicRoom room = clinicRoomRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Không tìm thấy phòng khám với ID: " + id));

        if (req.roomNumber != null && !req.roomNumber.trim().isEmpty()) {
            if (!req.roomNumber.trim().equalsIgnoreCase(room.getRoomNumber()) && clinicRoomRepository.existsByRoomNumber(req.roomNumber.trim())) {
                throw new IllegalArgumentException("Số phòng '" + req.roomNumber + "' đã tồn tại.");
            }
            room.setRoomNumber(req.roomNumber.trim());
        }
        if (req.name != null && !req.name.trim().isEmpty()) room.setName(req.name.trim());
        if (req.departmentId != null) room.setDepartmentId(req.departmentId);
        if (req.roomType != null) room.setRoomType(req.roomType.toUpperCase());
        if (req.isAvailable != null) room.setIsAvailable(req.isAvailable);

        ClinicRoom saved = clinicRoomRepository.save(room);

        auditLogRepository.save(new AuditLog(actorUserId, "UPDATE_ROOM", "clinic_rooms", String.valueOf(saved.getId()),
                "{\"roomNumber\":\"" + saved.getRoomNumber() + "\"}", ipAddress));

        ClinicRoomResponse res = new ClinicRoomResponse();
        res.id = saved.getId();
        res.departmentId = saved.getDepartmentId();
        departmentRepository.findById(saved.getDepartmentId()).ifPresent(d -> res.departmentName = d.getName());
        res.roomNumber = saved.getRoomNumber();
        res.name = saved.getName();
        res.roomType = saved.getRoomType();
        res.isAvailable = saved.getIsAvailable();
        return res;
    }

    @Transactional
    public ClinicRoomResponse toggleRoomAvailability(Long id, Long actorUserId, String ipAddress) {
        authService.validateAdminOrManager(actorUserId);

        ClinicRoom room = clinicRoomRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Không tìm thấy phòng khám với ID: " + id));

        room.setIsAvailable(!Boolean.TRUE.equals(room.getIsAvailable()));
        ClinicRoom saved = clinicRoomRepository.save(room);

        auditLogRepository.save(new AuditLog(actorUserId, "TOGGLE_ROOM_AVAILABILITY", "clinic_rooms", String.valueOf(saved.getId()),
                "{\"isAvailable\":" + saved.getIsAvailable() + "}", ipAddress));

        ClinicRoomResponse res = new ClinicRoomResponse();
        res.id = saved.getId();
        res.departmentId = saved.getDepartmentId();
        departmentRepository.findById(saved.getDepartmentId()).ifPresent(d -> res.departmentName = d.getName());
        res.roomNumber = saved.getRoomNumber();
        res.name = saved.getName();
        res.roomType = saved.getRoomType();
        res.isAvailable = saved.getIsAvailable();
        return res;
    }

    // =========================================================================
    // UC-NS04 & UC-NS05: Phân lịch & Xem lịch làm việc
    // =========================================================================
    public List<WorkShiftResponse> getAllShifts() {
        return workShiftRepository.findAllByOrderByStartTimeAsc().stream().map(s -> {
            WorkShiftResponse res = new WorkShiftResponse();
            res.id = s.getId();
            res.name = s.getName();
            res.startTime = s.getStartTime();
            res.endTime = s.getEndTime();
            return res;
        }).collect(Collectors.toList());
    }

    @Transactional
    public ScheduleResponse createSchedule(ScheduleCreateRequest req, Long actorUserId, String ipAddress) {
        authService.validateAdminOrManager(actorUserId);

        if (req.staffId == null || !staffRepository.existsById(req.staffId)) {
            throw new IllegalArgumentException("Vui lòng chọn nhân viên/bác sĩ hợp lệ.");
        }
        if (req.shiftId == null || !workShiftRepository.existsById(req.shiftId)) {
            throw new IllegalArgumentException("Vui lòng chọn ca làm việc hợp lệ.");
        }
        if (req.workDate == null) {
            throw new IllegalArgumentException("Vui lòng chọn ngày làm việc.");
        }

        // Kiểm tra nhân sự đã có lịch trong ca và ngày này chưa
        Optional<StaffSchedule> existing = staffScheduleRepository.findByStaffIdAndShiftIdAndWorkDate(req.staffId, req.shiftId, req.workDate);
        if (existing.filter(s -> !"CANCELLED".equalsIgnoreCase(s.getStatus())).isPresent()) {
            Staff s = staffRepository.findById(req.staffId).orElse(null);
            String name = s != null ? s.getFullName() : "Nhân viên";
            throw new IllegalArgumentException("Nhân viên " + name + " đã được phân lịch trong ca này vào ngày " + req.workDate);
        }

        if (leaveSwapRequestRepository.existsByStaffIdAndRequestTypeAndStatusAndLeaveDateAndScheduleIdIsNull(
                req.staffId, "LEAVE", "APPROVED", req.workDate)) {
            throw new IllegalArgumentException("Nhân viên đã được duyệt nghỉ phép ngày " + req.workDate + ", không thể xếp ca.");
        }

        requireShiftNotEnded(req.shiftId, req.workDate);
        Long roomId = resolveRoom(req);

        // Kiểm tra phòng khám đã có người trực ca này chưa (nếu có chọn phòng)
        if (roomId != null) {
            if (isRoomBusy(roomId, req)) {
                ClinicRoom r = clinicRoomRepository.findById(roomId).orElse(null);
                String roomName = r != null ? r.getName() : "Phòng";
                throw new IllegalArgumentException(roomName + " đã có bác sĩ/nhân sự được phân công trực trong ca này.");
            }
        }

        // Ca này từng bị hủy thì mở lại dòng cũ
        StaffSchedule schedule = existing.orElseGet(StaffSchedule::new);
        schedule.setStaffId(req.staffId);
        schedule.setShiftId(req.shiftId);
        schedule.setRoomId(roomId);
        schedule.setWorkDate(req.workDate);
        schedule.setNote(req.note);
        schedule.setStatus("SCHEDULED");

        StaffSchedule saved = staffScheduleRepository.save(schedule);

        auditLogRepository.save(new AuditLog(actorUserId, "CREATE_SCHEDULE", "staff_schedules", String.valueOf(saved.getId()),
                "{\"staffId\":" + saved.getStaffId() + ",\"date\":\"" + saved.getWorkDate() + "\"}", ipAddress));

        return toScheduleResponse(saved);
    }

    private boolean isRoomBusy(Long roomId, ScheduleCreateRequest req) {
        return staffScheduleRepository.existsByRoomIdAndShiftIdAndWorkDateAndStatusNot(roomId, req.shiftId, req.workDate, "CANCELLED");
    }

    /**
     * Bác sĩ trực tại phòng thuộc khoa của mình: không chọn phòng thì tự gắn phòng còn trống, chọn phòng khoa khác thì từ chối.
     * Nhân sự khác, hoặc bác sĩ chưa có khoa, giữ nguyên phòng được chọn.
     */
    private Long resolveRoom(ScheduleCreateRequest req) {
        Long requested = req.roomId != null && req.roomId > 0 ? req.roomId : null;
        Long departmentId = staffRepository.findById(req.staffId).filter(s -> s.getDepartmentId() != null)
                .filter(s -> userRepository.findById(s.getUserId()).map(u -> "doctor".equals(findStaffRole(u))).orElse(false))
                .map(Staff::getDepartmentId).orElse(null);
        if (departmentId == null) return requested;

        List<ClinicRoom> rooms = clinicRoomRepository.findByDepartmentId(departmentId).stream()
                .sorted(Comparator.comparing(ClinicRoom::getRoomNumber)).toList();
        if (requested != null) {
            if (rooms.stream().noneMatch(r -> r.getId().equals(requested))) {
                throw new IllegalArgumentException("Phòng đã chọn không thuộc khoa làm việc của bác sĩ.");
            }
            return requested;
        }
        List<ClinicRoom> usable = rooms.stream().filter(r -> Boolean.TRUE.equals(r.getIsAvailable())).toList();
        if (usable.isEmpty()) return null; // Khoa chưa có phòng hoạt động: vẫn xếp ca, phân phòng sau
        return usable.stream().map(ClinicRoom::getId).filter(id -> !isRoomBusy(id, req)).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Các phòng của khoa đã có người trực trong ca này."));
    }

    @Transactional
    public List<ScheduleResponse> batchCreateSchedules(ScheduleBatchCreateRequest req, Long actorUserId, String ipAddress) {
        authService.validateAdminOrManager(actorUserId);

        if (req.schedules == null || req.schedules.isEmpty()) {
            throw new IllegalArgumentException("Danh sách lịch làm việc không được rỗng.");
        }

        List<ScheduleResponse> results = new ArrayList<>();
        for (ScheduleCreateRequest item : req.schedules) {
            results.add(createSchedule(item, actorUserId, ipAddress));
        }
        return results;
    }

    @Transactional
    public ScheduleResponse updateSchedule(Long scheduleId, ScheduleCreateRequest req, Long actorUserId, String ipAddress) {
        authService.validateAdminOrManager(actorUserId);

        StaffSchedule schedule = staffScheduleRepository.findById(scheduleId)
                .orElseThrow(() -> new IllegalArgumentException("Không tìm thấy lịch làm việc ID: " + scheduleId));

        boolean moved = (req.shiftId != null && !req.shiftId.equals(schedule.getShiftId()))
                || (req.workDate != null && !req.workDate.equals(schedule.getWorkDate()));
        if (moved) {
            requireNoAttendance(scheduleId);
            requireShiftNotEnded(req.shiftId != null ? req.shiftId : schedule.getShiftId(),
                    req.workDate != null ? req.workDate : schedule.getWorkDate());
        }

        if (req.shiftId != null) schedule.setShiftId(req.shiftId);
        if (req.roomId != null) schedule.setRoomId(req.roomId);
        if (req.workDate != null) schedule.setWorkDate(req.workDate);
        if (req.note != null) schedule.setNote(req.note);

        StaffSchedule saved = staffScheduleRepository.save(schedule);

        auditLogRepository.save(new AuditLog(actorUserId, "UPDATE_SCHEDULE", "staff_schedules", String.valueOf(saved.getId()),
                "{\"staffId\":" + saved.getStaffId() + "}", ipAddress));

        return toScheduleResponse(saved);
    }

    private void requireShiftNotEnded(Long shiftId, LocalDate workDate) {
        workShiftRepository.findById(shiftId).ifPresent(shift -> {
            if (!LocalDateTime.now(clock).isBefore(workDate.atTime(shift.getEndTime()))) {
                throw new IllegalArgumentException(shift.getName() + " ngày "
                        + workDate.format(java.time.format.DateTimeFormatter.ofPattern("dd/MM/yyyy")) + " đã kết thúc, không thể xếp lịch.");
            }
        });
    }

    /** Số lịch hẹn chưa khám của bác sĩ nằm trong ca */
    public long countPendingAppointments(Long scheduleId) {
        StaffSchedule schedule = staffScheduleRepository.findById(scheduleId).orElse(null);
        WorkShift shift = findShift(scheduleId);
        if (shift == null || LocalDateTime.now(clock).isAfter(schedule.getWorkDate().atTime(shift.getEndTime()))) return 0;
        return appointmentRepository.findByDoctorIdAndAppointmentDateOrderByAppointmentTimeAsc(schedule.getStaffId(), schedule.getWorkDate()).stream()
                .filter(a -> !Set.of("CANCELLED", "COMPLETED", "NO_SHOW").contains(a.getStatus()))
                .filter(a -> !a.getAppointmentTime().isBefore(shift.getStartTime()) && a.getAppointmentTime().isBefore(shift.getEndTime()))
                .count();
    }

    /** Hủy ca nhưng giữ lại dòng lịch để tra cứu, và để hệ thống đặt hẹn biết bác sĩ nghỉ ca này */
    @Transactional
    public void cancelSchedule(Long scheduleId, Long actorUserId, String ipAddress) {
        authService.validateAdminOrManager(actorUserId);

        StaffSchedule schedule = staffScheduleRepository.findById(scheduleId)
                .orElseThrow(() -> new IllegalArgumentException("Không tìm thấy lịch làm việc ID: " + scheduleId));

        if ("CANCELLED".equalsIgnoreCase(schedule.getStatus())) {
            throw new IllegalArgumentException("Ca này đã được hủy trước đó.");
        }
        requireNoAttendance(scheduleId);
        schedule.setStatus("CANCELLED");
        staffScheduleRepository.save(schedule);

        auditLogRepository.save(new AuditLog(actorUserId, "CANCEL_SCHEDULE", "staff_schedules", String.valueOf(scheduleId),
                "{\"staffId\":" + schedule.getStaffId() + ",\"date\":\"" + schedule.getWorkDate() + "\"}", ipAddress));
    }

    public List<ScheduleResponse> getSchedules(LocalDate startDate, LocalDate endDate, Long departmentId, Long staffId, Long roomId) {
        LocalDate start = startDate != null ? startDate : LocalDate.now().minusDays(3);
        LocalDate end = endDate != null ? endDate : LocalDate.now().plusDays(14);

        List<StaffSchedule> list = staffScheduleRepository.findByWorkDateBetweenOrderByWorkDateAscShiftIdAsc(start, end);

        Map<Long, Staff> staffMap = staffRepository.findAll().stream().collect(Collectors.toMap(Staff::getId, s -> s, (a, b) -> a));

        return list.stream().filter(s -> {
            if (staffId != null && staffId > 0 && !staffId.equals(s.getStaffId())) return false;
            if (roomId != null && roomId > 0 && !roomId.equals(s.getRoomId())) return false;
            if (departmentId != null && departmentId > 0) {
                Staff st = staffMap.get(s.getStaffId());
                if (st == null || !departmentId.equals(st.getDepartmentId())) return false;
            }
            return true;
        }).map(this::toScheduleResponse).collect(Collectors.toList());
    }

    private ScheduleResponse toScheduleResponse(StaffSchedule s) {
        ScheduleResponse res = new ScheduleResponse();
        res.id = s.getId();
        res.staffId = s.getStaffId();
        res.shiftId = s.getShiftId();
        res.roomId = s.getRoomId();
        res.workDate = s.getWorkDate();
        res.note = s.getNote();
        res.status = s.getStatus();
        res.createdAt = s.getCreatedAt();

        staffRepository.findById(s.getStaffId()).ifPresent(st -> {
            res.staffCode = st.getStaffCode();
            res.staffName = st.getFullName();
            res.qualification = st.getQualification();
            res.departmentId = st.getDepartmentId();
            if (st.getDepartmentId() != null) {
                departmentRepository.findById(st.getDepartmentId()).ifPresent(d -> res.departmentName = d.getName());
            }
            if (st.getUserId() != null) {
                userRepository.findById(st.getUserId()).ifPresent(u -> {
                    if (u.getRoles() != null && !u.getRoles().isEmpty()) {
                        res.staffRole = u.getRoles().iterator().next().getName();
                    }
                });
            }
        });

        workShiftRepository.findById(s.getShiftId()).ifPresent(ws -> {
            res.shiftName = ws.getName();
            res.shiftStartTime = ws.getStartTime();
            res.shiftEndTime = ws.getEndTime();
        });

        if (s.getRoomId() != null) {
            clinicRoomRepository.findById(s.getRoomId()).ifPresent(r -> {
                res.roomNumber = r.getRoomNumber();
                res.roomName = r.getName();
            });
        }

        return res;
    }

    // =========================================================================
    // UC-NS06: Đăng ký nghỉ / đổi ca (Tác nhân: Bác sĩ / Nhân viên)
    // =========================================================================
    @Transactional
    public LeaveSwapResponse createLeaveSwapRequest(LeaveSwapCreateRequest req, Long actorUserId, String ipAddress) {
        Staff staff = staffRepository.findByUserId(actorUserId)
                .orElseThrow(() -> new IllegalArgumentException("Chỉ nhân sự nội bộ có hồ sơ mới có thể đăng ký nghỉ hoặc đổi ca."));

        if (req.reason == null || req.reason.trim().isEmpty()) {
            throw new IllegalArgumentException("Vui lòng ghi rõ lý do xin nghỉ hoặc đổi ca.");
        }

        String type = req.requestType != null ? req.requestType.toUpperCase() : "LEAVE";
        if ("LEAVE".equals(type) && req.leaveDate == null && req.scheduleId == null) {
            throw new IllegalArgumentException("Vui lòng chọn ngày hoặc ca xin nghỉ.");
        }
        if (req.scheduleId != null && staffScheduleRepository.findById(req.scheduleId)
                .filter(s -> staff.getId().equals(s.getStaffId())).isEmpty()) {
            throw new IllegalArgumentException("Ca làm việc đã chọn không phải của bạn.");
        }

        LeaveSwapRequest lsr = new LeaveSwapRequest();
        lsr.setStaffId(staff.getId());
        lsr.setRequestType(type);
        lsr.setScheduleId(req.scheduleId);
        lsr.setLeaveDate(req.leaveDate);
        lsr.setTargetStaffId(req.targetStaffId);
        lsr.setTargetDate(req.targetDate);
        lsr.setTargetShiftId(req.targetShiftId);
        lsr.setReason(req.reason.trim());
        lsr.setStatus("PENDING");

        LeaveSwapRequest saved = leaveSwapRequestRepository.save(lsr);

        auditLogRepository.save(new AuditLog(actorUserId, "SUBMIT_LEAVE_SWAP_REQUEST", "leave_swap_requests", String.valueOf(saved.getId()),
                "{\"type\":\"" + saved.getRequestType() + "\",\"staffId\":" + staff.getId() + "}", ipAddress));

        return toLeaveSwapResponse(saved);
    }

    public List<LeaveSwapResponse> getLeaveSwapRequests(Long actorUserId, String status) {
        boolean isManager = authService.isAdminOrManager(actorUserId);
        List<LeaveSwapRequest> list;

        if (isManager) {
            list = leaveSwapRequestRepository.findAllByOrderByCreatedAtDesc();
        } else {
            Staff staff = staffRepository.findByUserId(actorUserId).orElse(null);
            if (staff == null) return Collections.emptyList();
            list = leaveSwapRequestRepository.findByStaffIdOrderByCreatedAtDesc(staff.getId());
        }

        return list.stream().filter(r -> {
            if (status != null && !status.isEmpty() && !"ALL".equalsIgnoreCase(status)) {
                return status.equalsIgnoreCase(r.getStatus());
            }
            return true;
        }).map(this::toLeaveSwapResponse).collect(Collectors.toList());
    }

    @Transactional
    public LeaveSwapResponse reviewLeaveSwapRequest(Long requestId, LeaveSwapReviewRequest req, Long actorUserId, String ipAddress) {
        authService.validateAdminOrManager(actorUserId);

        LeaveSwapRequest lsr = leaveSwapRequestRepository.findById(requestId)
                .orElseThrow(() -> new IllegalArgumentException("Không tìm thấy yêu cầu nghỉ/đổi ca ID: " + requestId));

        if (!"PENDING".equalsIgnoreCase(lsr.getStatus())) {
            throw new IllegalArgumentException("Yêu cầu này đã được xét duyệt trước đó.");
        }
        String newStatus = req.status != null ? req.status.toUpperCase() : "APPROVED";
        lsr.setStatus(newStatus);
        lsr.setReviewerId(actorUserId);
        lsr.setReviewNote(req.reviewNote);
        lsr.setReviewedAt(LocalDateTime.now());

        // Nếu duyệt, tự động xử lý cập nhật lịch trực
        if ("APPROVED".equalsIgnoreCase(newStatus)) {
            if ("LEAVE".equalsIgnoreCase(lsr.getRequestType())) {
                // Đơn chỉ chọn ngày: hủy mọi ca trong ngày đó; ca đã chấm công thì giữ nguyên
                List<StaffSchedule> leaveSchedules = lsr.getScheduleId() != null
                        ? staffScheduleRepository.findById(lsr.getScheduleId()).stream().toList()
                        : staffScheduleRepository.findByStaffIdAndWorkDate(lsr.getStaffId(), lsr.getLeaveDate());
                String note = "Đã duyệt nghỉ phép: " + lsr.getReason();
                for (StaffSchedule s : leaveSchedules) {
                    if (attendanceRepository.existsByScheduleId(s.getId())) continue;
                    s.setStatus("CANCELLED");
                    s.setNote(note.length() > 255 ? note.substring(0, 255) : note);
                    staffScheduleRepository.save(s);
                }
            } else if ("SWAP".equalsIgnoreCase(lsr.getRequestType())) {
                // Đổi ca
                if (lsr.getScheduleId() != null && lsr.getTargetStaffId() != null) {
                    requireNoAttendance(lsr.getScheduleId());
                    staffScheduleRepository.findById(lsr.getScheduleId()).ifPresent(s -> {
                        s.setStaffId(lsr.getTargetStaffId());
                        s.setNote("Đã đổi ca từ nhân viên ID " + lsr.getStaffId());
                        staffScheduleRepository.save(s);
                    });
                }
            }
        }

        LeaveSwapRequest saved = leaveSwapRequestRepository.save(lsr);

        auditLogRepository.save(new AuditLog(actorUserId, "REVIEW_LEAVE_SWAP_REQUEST", "leave_swap_requests", String.valueOf(saved.getId()),
                "{\"status\":\"" + newStatus + "\"}", ipAddress));

        return toLeaveSwapResponse(saved);
    }

    private LeaveSwapResponse toLeaveSwapResponse(LeaveSwapRequest r) {
        LeaveSwapResponse res = new LeaveSwapResponse();
        res.id = r.getId();
        res.staffId = r.getStaffId();
        res.requestType = r.getRequestType();
        res.scheduleId = r.getScheduleId();
        res.leaveDate = r.getLeaveDate();
        res.targetStaffId = r.getTargetStaffId();
        res.targetDate = r.getTargetDate();
        res.targetShiftId = r.getTargetShiftId();
        res.reason = r.getReason();
        res.status = r.getStatus();
        res.reviewerId = r.getReviewerId();
        res.reviewNote = r.getReviewNote();
        res.reviewedAt = r.getReviewedAt();
        res.createdAt = r.getCreatedAt();

        staffRepository.findById(r.getStaffId()).ifPresent(s -> {
            res.staffName = s.getFullName();
            res.staffCode = s.getStaffCode();
        });

        if (r.getTargetStaffId() != null) {
            staffRepository.findById(r.getTargetStaffId()).ifPresent(s -> res.targetStaffName = s.getFullName());
        }

        if (r.getTargetShiftId() != null) {
            workShiftRepository.findById(r.getTargetShiftId()).ifPresent(ws -> res.targetShiftName = ws.getName());
        }

        if (r.getScheduleId() != null) {
            staffScheduleRepository.findById(r.getScheduleId()).ifPresent(s -> {
                res.currentWorkDate = s.getWorkDate();
                workShiftRepository.findById(s.getShiftId()).ifPresent(ws -> res.currentShiftName = ws.getName());
                if (s.getRoomId() != null) {
                    clinicRoomRepository.findById(s.getRoomId()).ifPresent(rm -> res.currentRoomName = rm.getName());
                }
            });
        }

        if (r.getReviewerId() != null) {
            userRepository.findById(r.getReviewerId()).ifPresent(u -> res.reviewerName = u.getUsername());
        }

        return res;
    }

    // =========================================================================
    // UC-NS07: Chấm công (Tác nhân: Nhân viên)
    // =========================================================================
    /** Số phút trễ hoặc về sớm được bỏ qua */
    private static final int GRACE_MINUTES = 15;

    private Clock clock = Clock.systemDefaultZone();

    private record ShiftSlot(StaffSchedule schedule, WorkShift shift) {}

    @Transactional
    public AttendanceResponse checkIn(Long actorUserId, AttendanceCheckInRequest req, String ipAddress) {
        Staff staff = requireStaffProfile(actorUserId);
        LocalDateTime now = LocalDateTime.now(clock);

        List<Attendance> todayRecords = attendanceRepository.findByStaffIdAndAttendanceDateOrderByCheckInTimeAsc(staff.getId(), now.toLocalDate());
        if (todayRecords.stream().anyMatch(StaffSchedulingService::isOpen)) {
            throw new IllegalArgumentException("Bạn đang trong ca làm việc. Vui lòng check-out trước khi vào ca mới.");
        }
        ShiftSlot slot = findNextShift(staff.getId(), now);
        if (slot == null && !todayRecords.isEmpty()) {
            throw new IllegalArgumentException("Bạn đã chấm công xong các ca hôm nay.");
        }

        Attendance attendance = newAttendance(staff.getId(), now.toLocalDate(), slot);
        attendance.setCheckInTime(now);
        attendance.setStatus(evaluate(attendance, slot != null ? slot.shift() : null));
        if (req != null) addNote(attendance, req.notes);
        Attendance saved = attendanceRepository.save(attendance);

        auditLogRepository.save(new AuditLog(actorUserId, "CHECK_IN", "attendances", String.valueOf(saved.getId()),
                "{\"status\":\"" + saved.getStatus() + "\"}", ipAddress));

        return toAttendanceResponse(saved);
    }

    @Transactional
    public AttendanceResponse checkOut(Long actorUserId, AttendanceCheckOutRequest req, String ipAddress) {
        Staff staff = requireStaffProfile(actorUserId);
        LocalDateTime now = LocalDateTime.now(clock);
        LocalDate today = now.toLocalDate();

        Attendance attendance = attendanceRepository.findByStaffIdAndAttendanceDateOrderByCheckInTimeAsc(staff.getId(), today)
                .stream().filter(StaffSchedulingService::isOpen).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Bạn chưa check-in, hoặc đã check-out ca hôm nay rồi."));
        WorkShift shift = findShift(attendance.getScheduleId());

        // Làm liền nhiều ca mà chỉ check-out một lần: đã qua nửa ca kế tiếp thì tính là có làm ca đó
        if (shift != null) {
            for (ShiftSlot next : findPendingShifts(staff.getId(), today)) {
                LocalTime start = next.shift().getStartTime();
                LocalDateTime middle = today.atTime(start)
                        .plus(Duration.between(start, next.shift().getEndTime()).dividedBy(2));
                if (start.isBefore(shift.getEndTime()) || now.isBefore(middle)) continue;

                attendance.setCheckOutTime(today.atTime(shift.getEndTime()));
                attendance.setStatus(evaluate(attendance, shift));
                attendanceRepository.save(attendance);

                attendance = newAttendance(staff.getId(), today, next);
                attendance.setCheckInTime(today.atTime(start));
                addNote(attendance, "Làm liền từ " + shift.getName());
                shift = next.shift();
            }
        }

        attendance.setCheckOutTime(now);
        attendance.setStatus(evaluate(attendance, shift));
        if (req != null) addNote(attendance, req.notes);
        Attendance saved = attendanceRepository.save(attendance);

        auditLogRepository.save(new AuditLog(actorUserId, "CHECK_OUT", "attendances", String.valueOf(saved.getId()),
                "{\"checkOut\":\"" + now + "\"}", ipAddress));

        return toAttendanceResponse(saved);
    }

    public AttendanceTodayResponse getTodayAttendance(Long actorUserId) {
        Staff staff = requireStaffProfile(actorUserId);
        LocalDateTime now = LocalDateTime.now(clock);
        List<Attendance> records = attendanceRepository.findByStaffIdAndAttendanceDateOrderByCheckInTimeAsc(staff.getId(), now.toLocalDate());
        Attendance open = records.stream().filter(StaffSchedulingService::isOpen).findFirst().orElse(null);
        ShiftSlot next = findNextShift(staff.getId(), now);

        AttendanceTodayResponse res = new AttendanceTodayResponse();
        res.action = open != null ? "CHECK_OUT" : next != null || records.isEmpty() ? "CHECK_IN" : "DONE";
        if (open != null) {
            res.current = toAttendanceResponse(open);
        } else if (!records.isEmpty()) {
            res.current = toAttendanceResponse(records.get(records.size() - 1));
        }
        if (next != null) {
            res.nextShiftName = next.shift().getName();
            res.nextStartTime = next.shift().getStartTime();
            res.nextEndTime = next.shift().getEndTime();
        }
        return res;
    }

    /** Quản lý sửa công khi nhân viên quên chấm hoặc chấm sai; luôn lưu người sửa và lý do */
    @Transactional
    public AttendanceResponse adjustAttendance(AttendanceAdjustRequest req, Long actorUserId, String ipAddress) {
        authService.validateAdminOrManager(actorUserId);
        String reason = req.reason != null ? req.reason.trim() : "";
        if (reason.isEmpty()) throw new IllegalArgumentException("Vui lòng nhập lý do sửa công.");
        if (reason.length() > 255) throw new IllegalArgumentException("Lý do sửa công tối đa 255 ký tự.");
        if (req.checkInTime == null) throw new IllegalArgumentException("Vui lòng nhập giờ vào.");
        if (req.checkOutTime != null && !req.checkOutTime.isAfter(req.checkInTime)) {
            throw new IllegalArgumentException("Giờ ra phải sau giờ vào.");
        }

        Attendance attendance;
        if (req.attendanceId != null) {
            attendance = attendanceRepository.findById(req.attendanceId)
                    .orElseThrow(() -> new IllegalArgumentException("Không tìm thấy dữ liệu chấm công."));
        } else if (req.scheduleId != null) {
            StaffSchedule schedule = staffScheduleRepository.findById(req.scheduleId)
                    .filter(s -> !"CANCELLED".equalsIgnoreCase(s.getStatus()))
                    .orElseThrow(() -> new IllegalArgumentException("Không tìm thấy ca làm việc, hoặc ca đã bị hủy."));
            attendance = attendanceRepository.findByScheduleId(schedule.getId())
                    .orElseGet(() -> newAttendance(schedule.getStaffId(), schedule.getWorkDate(), new ShiftSlot(schedule, null)));
        } else {
            throw new IllegalArgumentException("Vui lòng chọn ca cần sửa công.");
        }

        Long staffId = attendance.getStaffId();
        if (staffRepository.findByUserId(actorUserId).filter(s -> s.getId().equals(staffId)).isPresent()) {
            throw new IllegalArgumentException("Bạn không thể tự sửa công của mình. Vui lòng nhờ quản lý khác.");
        }
        LocalDateTime now = LocalDateTime.now(clock);
        LocalDateTime checkIn = attendance.getAttendanceDate().atTime(req.checkInTime);
        LocalDateTime checkOut = req.checkOutTime != null ? attendance.getAttendanceDate().atTime(req.checkOutTime) : null;
        if (checkIn.isAfter(now) || (checkOut != null && checkOut.isAfter(now))) {
            throw new IllegalArgumentException("Giờ vào và giờ ra không được ở tương lai.");
        }

        String before = attendance.getCheckInTime() + " - " + attendance.getCheckOutTime();
        attendance.setCheckInTime(checkIn);
        attendance.setCheckOutTime(checkOut);
        attendance.setStatus(evaluate(attendance, findShift(attendance.getScheduleId())));
        attendance.setAdjustedBy(actorUserId);
        attendance.setAdjustReason(reason);
        attendance.setAdjustedAt(now);
        Attendance saved = attendanceRepository.save(attendance);

        auditLogRepository.save(new AuditLog(actorUserId, "ADJUST_ATTENDANCE", "attendances", String.valueOf(saved.getId()),
                "{\"before\":\"" + before + "\",\"after\":\"" + checkIn + " - " + checkOut + "\"}", ipAddress));

        return toAttendanceResponse(saved);
    }

    public List<AttendanceResponse> getMyAttendance(Long actorUserId, LocalDate startDate, LocalDate endDate) {
        Staff staff = requireStaffProfile(actorUserId);
        LocalDate today = LocalDate.now(clock);
        LocalDate start = startDate != null ? startDate : today.minusDays(30);
        LocalDate end = endDate != null ? endDate : today;

        return withAbsences(
                attendanceRepository.findByStaffIdAndAttendanceDateBetweenOrderByAttendanceDateDesc(staff.getId(), start, end),
                staffScheduleRepository.findByStaffIdAndWorkDateBetweenOrderByWorkDateAsc(staff.getId(), start, end));
    }

    public List<AttendanceResponse> getAllAttendances(LocalDate startDate, LocalDate endDate, Long departmentId, Long staffId) {
        LocalDate today = LocalDate.now(clock);
        LocalDate start = startDate != null ? startDate : today.minusDays(7);
        LocalDate end = endDate != null ? endDate : today;

        Set<Long> staffIds = staffRepository.findAll().stream()
                .filter(s -> staffId == null || staffId <= 0 || staffId.equals(s.getId()))
                .filter(s -> departmentId == null || departmentId <= 0 || departmentId.equals(s.getDepartmentId()))
                .map(Staff::getId).collect(Collectors.toSet());

        return withAbsences(
                attendanceRepository.findByAttendanceDateBetweenOrderByAttendanceDateDesc(start, end)
                        .stream().filter(a -> staffIds.contains(a.getStaffId())).toList(),
                staffScheduleRepository.findByWorkDateBetweenOrderByWorkDateAscShiftIdAsc(start, end)
                        .stream().filter(s -> staffIds.contains(s.getStaffId())).toList());
    }

    /** Ghép thêm dòng "Vắng" cho các ca đã kết thúc mà không có chấm công */
    private List<AttendanceResponse> withAbsences(List<Attendance> attendances, List<StaffSchedule> schedules) {
        LocalDateTime now = LocalDateTime.now(clock);
        Map<Long, WorkShift> shifts = workShiftRepository.findAll().stream().collect(Collectors.toMap(WorkShift::getId, s -> s));
        Set<Long> attended = attendances.stream().map(Attendance::getScheduleId).filter(Objects::nonNull).collect(Collectors.toSet());

        List<AttendanceResponse> result = new ArrayList<>(attendances.stream().map(this::toAttendanceResponse).toList());
        for (StaffSchedule s : schedules) {
            WorkShift shift = shifts.get(s.getShiftId());
            if (shift == null || attended.contains(s.getId()) || "CANCELLED".equalsIgnoreCase(s.getStatus())
                    || now.isBefore(s.getWorkDate().atTime(shift.getEndTime()))) continue;
            Attendance absent = newAttendance(s.getStaffId(), s.getWorkDate(), new ShiftSlot(s, shift));
            absent.setStatus("ABSENT");
            result.add(toAttendanceResponse(absent));
        }
        result.sort(Comparator.comparing((AttendanceResponse r) -> r.attendanceDate).reversed()
                .thenComparing(r -> r.staffName, Comparator.nullsLast(Comparator.naturalOrder()))
                .thenComparing(r -> r.expectedStartTime, Comparator.nullsLast(Comparator.naturalOrder())));
        return result;
    }

    private Staff requireStaffProfile(Long userId) {
        return staffRepository.findByUserId(userId)
                .orElseThrow(() -> new IllegalArgumentException("Tài khoản chưa được liên kết hồ sơ nhân viên để thực hiện chấm công."));
    }

    private void requireNoAttendance(Long scheduleId) {
        if (attendanceRepository.existsByScheduleId(scheduleId)) {
            throw new IllegalArgumentException("Ca này đã có dữ liệu chấm công nên không thể hủy hoặc chuyển.");
        }
    }

    private static boolean isOpen(Attendance a) {
        return a.getCheckInTime() != null && a.getCheckOutTime() == null;
    }

    private WorkShift findShift(Long scheduleId) {
        if (scheduleId == null) return null;
        return staffScheduleRepository.findById(scheduleId)
                .flatMap(s -> workShiftRepository.findById(s.getShiftId())).orElse(null);
    }

    private Attendance newAttendance(Long staffId, LocalDate date, ShiftSlot slot) {
        Attendance attendance = new Attendance();
        attendance.setStaffId(staffId);
        attendance.setAttendanceDate(date);
        attendance.setScheduleId(slot != null ? slot.schedule().getId() : null);
        return attendance;
    }

    /** Các ca trong ngày chưa hủy và chưa chấm công, theo giờ bắt đầu */
    private List<ShiftSlot> findPendingShifts(Long staffId, LocalDate date) {
        return staffScheduleRepository.findByStaffIdAndWorkDate(staffId, date).stream()
                .filter(s -> !"CANCELLED".equalsIgnoreCase(s.getStatus()))
                .filter(s -> !attendanceRepository.existsByScheduleId(s.getId()))
                .map(s -> new ShiftSlot(s, workShiftRepository.findById(s.getShiftId()).orElse(null)))
                .filter(slot -> slot.shift() != null)
                .sorted(Comparator.comparing(slot -> slot.shift().getStartTime()))
                .toList();
    }

    /** Ca sẽ được chấm nếu check-in lúc này; ca sắp hết trong 30 phút thì nhường cho ca sau */
    private ShiftSlot findNextShift(Long staffId, LocalDateTime now) {
        List<ShiftSlot> slots = findPendingShifts(staffId, now.toLocalDate()).stream()
                .filter(slot -> now.toLocalTime().isBefore(slot.shift().getEndTime())).toList();
        if (slots.isEmpty()) return null;
        boolean almostOver = !now.toLocalTime().isBefore(slots.get(0).shift().getEndTime().minusMinutes(30));
        return almostOver && slots.size() > 1 ? slots.get(1) : slots.get(0);
    }

    private static int minutesLate(Attendance a, WorkShift shift) {
        if (a.getCheckInTime() == null) return 0;
        return (int) Math.max(0, Duration.between(a.getAttendanceDate().atTime(shift.getStartTime()), a.getCheckInTime()).toMinutes());
    }

    private static int minutesEarly(Attendance a, WorkShift shift) {
        if (a.getCheckOutTime() == null) return 0;
        return (int) Math.max(0, Duration.between(a.getCheckOutTime(), a.getAttendanceDate().atTime(shift.getEndTime())).toMinutes());
    }

    private static String evaluate(Attendance a, WorkShift shift) {
        if (shift == null) return "UNSCHEDULED";
        boolean late = minutesLate(a, shift) > GRACE_MINUTES;
        boolean early = minutesEarly(a, shift) > GRACE_MINUTES;
        return late && early ? "LATE_AND_EARLY_LEAVE" : late ? "LATE" : early ? "EARLY_LEAVE" : "ON_TIME";
    }

    /** Thời gian làm thực tế, chỉ tính trong khung giờ của ca (đến sớm, về muộn không cộng thêm) */
    private static Integer minutesWorked(Attendance a, WorkShift shift) {
        if (a.getCheckInTime() == null || a.getCheckOutTime() == null) return null;
        LocalDateTime from = a.getCheckInTime();
        LocalDateTime to = a.getCheckOutTime();
        if (shift != null) {
            LocalDateTime start = a.getAttendanceDate().atTime(shift.getStartTime());
            LocalDateTime end = a.getAttendanceDate().atTime(shift.getEndTime());
            if (from.isBefore(start)) from = start;
            if (to.isAfter(end)) to = end;
        }
        return (int) Math.max(0, Duration.between(from, to).toMinutes());
    }

    private static void addNote(Attendance a, String text) {
        if (text == null || text.isBlank()) return;
        a.setNotes(a.getNotes() != null && !a.getNotes().isBlank() ? a.getNotes() + " | " + text.trim() : text.trim());
    }

    private AttendanceResponse toAttendanceResponse(Attendance a) {
        AttendanceResponse res = new AttendanceResponse();
        res.id = a.getId();
        res.staffId = a.getStaffId();
        res.scheduleId = a.getScheduleId();
        res.attendanceDate = a.getAttendanceDate();
        res.checkInTime = a.getCheckInTime();
        res.checkOutTime = a.getCheckOutTime();
        res.status = a.getStatus();
        res.notes = a.getNotes();
        res.adjustReason = a.getAdjustReason();
        if (a.getAdjustedBy() != null) {
            userRepository.findById(a.getAdjustedBy()).ifPresent(u -> res.adjustedByName = u.getUsername());
        }

        staffRepository.findById(a.getStaffId()).ifPresent(s -> {
            res.staffCode = s.getStaffCode();
            res.staffName = s.getFullName();
            if (s.getDepartmentId() != null) {
                departmentRepository.findById(s.getDepartmentId()).ifPresent(d -> res.departmentName = d.getName());
            }
        });

        WorkShift shift = findShift(a.getScheduleId());
        res.workedMinutes = minutesWorked(a, shift);
        LocalDateTime due = a.getAttendanceDate().plusDays(1).atStartOfDay();
        if (shift != null) {
            res.shiftName = shift.getName();
            res.expectedStartTime = shift.getStartTime();
            res.expectedEndTime = shift.getEndTime();
            res.lateMinutes = minutesLate(a, shift);
            res.earlyMinutes = minutesEarly(a, shift);
            due = a.getAttendanceDate().atTime(shift.getEndTime());
        }
        res.missingCheckOut = isOpen(a) && LocalDateTime.now(clock).isAfter(due);

        return res;
    }
}
