package com.clinic.clinic_management.service;

import com.clinic.clinic_management.dto.AccountDtos.CreateAccountRequest;
import com.clinic.clinic_management.dto.AccountDtos.SurplusAccountDto;
import com.clinic.clinic_management.dto.AuthDtos.UserSummary;
import com.clinic.clinic_management.dto.StaffSchedulingDtos.StaffCreateRequest;
import com.clinic.clinic_management.entity.AuditLog;
import com.clinic.clinic_management.entity.Permission;
import com.clinic.clinic_management.entity.Role;
import com.clinic.clinic_management.entity.User;
import com.clinic.clinic_management.repository.AuditLogRepository;
import com.clinic.clinic_management.repository.PatientRepository;
import com.clinic.clinic_management.repository.PermissionRepository;
import com.clinic.clinic_management.repository.RoleRepository;
import com.clinic.clinic_management.repository.StaffRepository;
import com.clinic.clinic_management.repository.UserRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

@Service
public class AccountManagementService {

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private RoleRepository roleRepository;

    @Autowired
    private PermissionRepository permissionRepository;

    @Autowired
    private AuditLogRepository auditLogRepository;

    @Autowired
    private StaffRepository staffRepository;

    @Autowired
    private PatientRepository patientRepository;

    @Autowired
    private AuthService authService;

    @Autowired
    private KeycloakAdminClient keycloakAdminClient;

    @Autowired
    private StaffSchedulingService staffSchedulingService;

    @Autowired
    private RolePermissionService rolePermissionService;

    @org.springframework.beans.factory.annotation.Value("${keycloak.server-url:http://localhost:8081}")
    private String keycloakServerUrl;

    @org.springframework.beans.factory.annotation.Value("${keycloak.admin.username:admin}")
    private String keycloakAdminUser;

    @org.springframework.beans.factory.annotation.Value("${keycloak.admin.password:admin_password}")
    private String keycloakAdminPassword;

    private final BCryptPasswordEncoder passwordEncoder = new BCryptPasswordEncoder();

    public List<UserSummary> getAllAccounts() {
        return userRepository.findAll().stream()
                .map(authService::toUserSummary)
                .collect(Collectors.toList());
    }

    public List<UserSummary> getAllAccounts(Long requesterId) {
        authService.validatePermission(requesterId, "USER_VIEW");
        try {
            syncUsersFromKeycloak();
        } catch (Exception ignored) {}
        return getAllAccounts();
    }

    @Transactional
    public UserSummary createAccount(CreateAccountRequest request, Long adminId, String ipAddress) {
        authService.validatePermission(adminId, "USER_CREATE");
        if (request.getUsername() == null || request.getUsername().trim().isEmpty()) {
            throw new IllegalArgumentException("Tên đăng nhập không được để trống.");
        }
        if (userRepository.existsByUsername(request.getUsername().trim())) {
            throw new IllegalArgumentException("Tên đăng nhập '" + request.getUsername() + "' đã được sử dụng.");
        }
        String email = AccountEmailValidator.normalize(request.getEmail());
        if (userRepository.findFirstByEmailIgnoreCase(email).isPresent()) {
            throw new IllegalArgumentException("Email '" + email + "' đã được sử dụng.");
        }
        if (request.getPhone() != null && !request.getPhone().trim().isEmpty() && userRepository.existsByPhone(request.getPhone().trim())) {
            throw new IllegalArgumentException("Số điện thoại '" + request.getPhone() + "' đã được sử dụng.");
        }

        User user = new User();
        user.setUsername(request.getUsername().trim());
        String rawPassword = (request.getPassword() != null && !request.getPassword().trim().isEmpty())
                ? request.getPassword().trim()
                : "CarePlus@123";
        user.setPasswordHash(passwordEncoder.encode(rawPassword));
        user.setEmail(email);
        user.setPhone(request.getPhone() != null && !request.getPhone().isBlank() ? request.getPhone().trim() : null);
        user.setIsActive(true);
        user.setIsVerified(true);
        user.setCreatedAt(LocalDateTime.now());
        user.setUpdatedAt(LocalDateTime.now());

        // Assign roles
        if (request.getRoleCodes() != null && !request.getRoleCodes().isEmpty()) {
            Set<Role> roles = new HashSet<>();
            for (String code : request.getRoleCodes()) {
                roleRepository.findByCode(code.toLowerCase()).ifPresent(roles::add);
            }
            user.setRoles(roles);
        } else {
            roleRepository.findByCode("patient").ifPresent(r -> user.setRoles(Set.of(r)));
        }

        User saved = userRepository.save(user);

        // Mọi vai trò nội bộ đều cần hồ sơ nhân viên; bác sĩ có thêm hồ sơ bác sĩ thì mới xuất hiện khi đặt lịch
        String staffRole = StaffSchedulingService.findStaffRole(saved);
        if (staffRole != null) {
            boolean isDoctor = "doctor".equals(staffRole);
            if (isDoctor && request.getDepartmentId() == null) {
                throw new IllegalArgumentException("Bác sĩ bắt buộc phải được gán Khoa/Phòng ban công tác.");
            }
            StaffCreateRequest staff = new StaffCreateRequest();
            staff.userId = saved.getId();
            staff.roleCode = staffRole;
            staff.fullName = request.getFullName();
            staff.gender = request.getGender();
            staff.departmentId = request.getDepartmentId();
            staff.qualification = request.getQualification();
            if (isDoctor) {
                staff.specialty = request.getSpecialty();
                staff.licenseNumber = request.getLicenseNumber();
                staff.consultationFee = request.getConsultationFee();
            }
            staffSchedulingService.saveNewStaff(staff, adminId, ipAddress);
        }

        // Tạo luôn trên Keycloak; nếu Keycloak lỗi thì transaction rollback, không lưu tài khoản nội bộ
        keycloakAdminClient.createUser(saved.getUsername(), saved.getEmail(), request.getFullName(), rawPassword,
                saved.getRoles().stream().map(Role::getCode).collect(Collectors.toList()));

        // Audit log
        AuditLog log = new AuditLog(adminId, "CREATE_USER", "users", String.valueOf(saved.getId()),
                "{\"username\":\"" + saved.getUsername() + "\",\"roles\":\"" + request.getRoleCodes() + "\"}", ipAddress);
        auditLogRepository.save(log);

        return authService.toUserSummary(saved);
    }

    @Transactional
    public UserSummary toggleAccountStatus(Long userId, Boolean isActive, String reason, Long adminId, String ipAddress) {
        authService.validatePermission(adminId, "USER_LOCK");
        Optional<User> userOpt = userRepository.findById(userId);
        if (userOpt.isEmpty()) {
            throw new IllegalArgumentException("Không tìm thấy tài khoản với ID: " + userId);
        }

        User user = userOpt.get();

        if (isAdmin(user) && !authService.isAdmin(adminId)) {
            throw new IllegalArgumentException("Quản lý không có quyền khóa tài khoản của Quản trị viên.");
        }

        // Kiểm tra ràng buộc khi khóa tài khoản
        if (Boolean.FALSE.equals(isActive)) {
            if (user.getId().equals(adminId)) {
                throw new IllegalArgumentException("Bạn không thể tự khóa tài khoản quản trị của chính mình.");
            }
            boolean isTargetSuperAdmin = user.getRoles() != null && user.getRoles().stream()
                    .anyMatch(r -> "admin".equalsIgnoreCase(r.getCode()));
            if (isTargetSuperAdmin) {
                long activeAdminCount = userRepository.findAll().stream()
                        .filter(u -> Boolean.TRUE.equals(u.getIsActive()))
                        .filter(u -> u.getRoles() != null && u.getRoles().stream().anyMatch(r -> "admin".equalsIgnoreCase(r.getCode())))
                        .count();
                if (activeAdminCount <= 1) {
                    throw new IllegalArgumentException("Không thể khóa tài khoản Quản trị viên (Admin) duy nhất còn hoạt động trong hệ thống.");
                }
            }
        }

        user.setIsActive(isActive);
        user.setUpdatedAt(LocalDateTime.now());
        User updated = userRepository.save(user);

        // Khóa cả trên Keycloak để người bị khóa không đăng nhập được và bị đăng xuất ngay
        keycloakAdminClient.setUserEnabled(user.getUsername(), user.getEmail(), !Boolean.FALSE.equals(isActive));

        String action = Boolean.TRUE.equals(isActive) ? "UNLOCK_USER" : "LOCK_USER";
        AuditLog log = new AuditLog(adminId, action, "users", String.valueOf(userId),
                "{\"targetUser\":\"" + user.getUsername() + "\",\"isActive\":" + isActive + ",\"reason\":\"" + (reason != null ? reason : "") + "\"}", ipAddress);
        auditLogRepository.save(log);

        return authService.toUserSummary(updated);
    }

    @Transactional
    public Map<String, Object> syncUsersFromKeycloak(Long requesterId) {
        authService.validatePermission(requesterId, "USER_VIEW");
        return syncUsersFromKeycloak();
    }

    @Transactional
    public Map<String, Object> syncUsersFromKeycloak() {
        int syncedCount = 0;
        int lockedCount = 0;
        List<SurplusAccountDto> surplusAccounts = List.of();
        try {
            java.net.http.HttpClient client = java.net.http.HttpClient.newHttpClient();

            // 1. Lấy token admin từ Keycloak
            String form = "grant_type=password&client_id=admin-cli&username=" + keycloakAdminUser + "&password=" + keycloakAdminPassword;
            java.net.http.HttpRequest tokenReq = java.net.http.HttpRequest.newBuilder()
                    .uri(java.net.URI.create(keycloakServerUrl + "/realms/master/protocol/openid-connect/token"))
                    .header("Content-Type", "application/x-www-form-urlencoded")
                    .POST(java.net.http.HttpRequest.BodyPublishers.ofString(form))
                    .build();
            java.net.http.HttpResponse<String> tokenRes = client.send(tokenReq, java.net.http.HttpResponse.BodyHandlers.ofString());
            Matcher tokenMatcher = Pattern.compile("\"access_token\"\\s*:\\s*\"([^\"]+)\"").matcher(tokenRes.body());
            if (!tokenMatcher.find()) {
                return Map.of("success", false, "message", "Không thể lấy token xác thực quản trị.");
            }
            String token = tokenMatcher.group(1);

            // 2. Đồng bộ quyền hạn (Composite Roles) của từng Realm Role từ Keycloak về MySQL
            try {
                java.net.http.HttpRequest clientReq = java.net.http.HttpRequest.newBuilder()
                        .uri(java.net.URI.create(keycloakServerUrl + "/admin/realms/clinic-realm/clients?clientId=clinic-frontend"))
                        .header("Authorization", "Bearer " + token)
                        .GET()
                        .build();
                java.net.http.HttpResponse<String> clientRes = client.send(clientReq, java.net.http.HttpResponse.BodyHandlers.ofString());
                Matcher clientIdM = Pattern.compile("\"id\"\\s*:\\s*\"([^\"]+)\"").matcher(clientRes.body());
                if (clientIdM.find()) {
                    String clientUuid = clientIdM.group(1);
                    List<Role> allDbRoles = roleRepository.findAll();
                    for (Role dbRole : allDbRoles) {
                        java.net.http.HttpRequest compReq = java.net.http.HttpRequest.newBuilder()
                                .uri(java.net.URI.create(keycloakServerUrl + "/admin/realms/clinic-realm/roles/" + dbRole.getCode() + "/composites/clients/" + clientUuid))
                                .header("Authorization", "Bearer " + token)
                                .GET()
                                .build();
                        java.net.http.HttpResponse<String> compRes = client.send(compReq, java.net.http.HttpResponse.BodyHandlers.ofString());
                        if (compRes.statusCode() == 200) {
                            Set<Permission> exactPerms = new HashSet<>();
                            Matcher permNameM = Pattern.compile("\"name\"\\s*:\\s*\"([^\"]+)\"").matcher(compRes.body());
                            while (permNameM.find()) {
                                String pCode = permNameM.group(1).trim().toUpperCase();
                                permissionRepository.findByCode(pCode).ifPresent(exactPerms::add);
                            }
                            dbRole.setPermissions(exactPerms);
                            roleRepository.save(dbRole);
                        }
                    }
                }
            } catch (Exception ignored) {}

            // 3. Lấy danh sách toàn bộ users từ clinic-realm (Keycloak chỉ trả tối đa 100 user mỗi lần nên phải phân trang)
            final int pageSize = 100;
            List<String> userChunks = new ArrayList<>();
            for (int first = 0; ; first += pageSize) {
                java.net.http.HttpRequest usersReq = java.net.http.HttpRequest.newBuilder()
                        .uri(java.net.URI.create(keycloakServerUrl + "/admin/realms/clinic-realm/users?first=" + first + "&max=" + pageSize))
                        .header("Authorization", "Bearer " + token)
                        .GET()
                        .build();
                java.net.http.HttpResponse<String> usersRes = client.send(usersReq, java.net.http.HttpResponse.BodyHandlers.ofString());
                if (usersRes.statusCode() != 200) {
                    return Map.of("success", false, "message", "Không thể lấy danh sách tài khoản từ Keycloak.");
                }

                // Phân tách các phần tử theo dấu phẩy giữa các object
                String cleaned = usersRes.body().trim();
                if (cleaned.startsWith("[")) cleaned = cleaned.substring(1);
                if (cleaned.endsWith("]")) cleaned = cleaned.substring(0, cleaned.length() - 1);
                if (cleaned.isBlank()) break;
                String[] page = cleaned.split("(?<=\\})\\s*,\\s*(?=\\{)");
                userChunks.addAll(Arrays.asList(page));
                if (page.length < pageSize) break;
            }
            Set<Long> presentUserIds = new HashSet<>();

            for (String chunk : userChunks) {
                Matcher idM = Pattern.compile("\"id\"\\s*:\\s*\"([^\"]+)\"").matcher(chunk);
                Matcher userM = Pattern.compile("\"username\"\\s*:\\s*\"([^\"]+)\"").matcher(chunk);
                Matcher emailM = Pattern.compile("\"email\"\\s*:\\s*\"([^\"]+)\"").matcher(chunk);

                if (!userM.find()) continue;
                String username = userM.group(1).trim();
                String email = emailM.find() ? emailM.group(1).trim() : null;
                String userId = idM.find() ? idM.group(1).trim() : null;

                Set<String> roleCodes = new HashSet<>();
                if (userId != null) {
                    try {
                        java.net.http.HttpRequest rolesReq = java.net.http.HttpRequest.newBuilder()
                                .uri(java.net.URI.create(keycloakServerUrl + "/admin/realms/clinic-realm/users/" + userId + "/role-mappings/realm"))
                                .header("Authorization", "Bearer " + token)
                                .GET()
                                .build();
                        java.net.http.HttpResponse<String> rolesRes = client.send(rolesReq, java.net.http.HttpResponse.BodyHandlers.ofString());
                        Matcher roleNameM = Pattern.compile("\"name\"\\s*:\\s*\"([^\"]+)\"").matcher(rolesRes.body());
                        while (roleNameM.find()) {
                            String rName = roleNameM.group(1);
                            if (!"default-roles-clinic-realm".equals(rName) && !"offline_access".equals(rName) && !"uma_authorization".equals(rName)) {
                                roleCodes.add(rName);
                            }
                        }
                    } catch (Exception ignored) {}
                }

                var synced = authService.syncKeycloakUser(username, email, username, roleCodes, null, "127.0.0.1");
                if (synced.getUser() != null) {
                    presentUserIds.add(synced.getUser().getId());
                }
                syncedCount++;
            }

            // 4. Khóa các tài khoản đã bị xóa trên Keycloak. Bỏ qua nếu có user không đọc được, tránh khóa nhầm
            if (syncedCount > 0 && syncedCount == userChunks.size()) {
                lockedCount = lockAccountsDeletedFromKeycloak(presentUserIds);
                surplusAccounts = findSurplusAccounts(presentUserIds);
            }
        } catch (Exception e) {
            System.err.println("Lỗi đồng bộ Keycloak: " + e.getMessage());
            return Map.of("success", false, "message", "Không thể đồng bộ với Keycloak: " + e.getMessage());
        }
        String message = "Đã đồng bộ thành công " + syncedCount + " tài khoản và phân quyền.";
        if (lockedCount > 0) {
            message += " Đã khóa " + lockedCount + " tài khoản không còn trên Keycloak.";
        }
        return Map.of("success", true, "message", message, "syncedCount", syncedCount, "lockedCount", lockedCount, "surplusAccounts", surplusAccounts);
    }

    private List<SurplusAccountDto> findSurplusAccounts(Set<Long> presentUserIds) {
        return userRepository.findAll().stream()
                .filter(u -> !presentUserIds.contains(u.getId()))
                .map(u -> new SurplusAccountDto(u.getId(), u.getUsername(), u.getEmail(), staffRepository.existsByUserId(u.getId())))
                .collect(Collectors.toList());
    }

    /**
     * Xóa hẳn các tài khoản thừa mà quản trị viên đã xác nhận. Đồng bộ lại với Keycloak ngay trước khi xóa
     * để không xóa nhầm tài khoản vừa được tạo trên Keycloak.
     */
    @Transactional
    public int purgeSurplusAccounts(Collection<Long> confirmedUserIds, Long adminId, String ipAddress) {
        if (adminId == null || userRepository.findById(adminId).filter(this::isAdmin).isEmpty()) {
            throw new SecurityException("Chỉ quản trị hệ thống mới được xóa tài khoản.");
        }
        Map<String, Object> syncResult = syncUsersFromKeycloak();
        if (!Boolean.TRUE.equals(syncResult.get("success"))) {
            throw new IllegalArgumentException(String.valueOf(syncResult.get("message")));
        }
        @SuppressWarnings("unchecked")
        List<SurplusAccountDto> surplus = (List<SurplusAccountDto>) syncResult.get("surplusAccounts");
        return deleteSurplusAccounts(surplus, confirmedUserIds, adminId, ipAddress);
    }

    @Transactional
    public int deleteSurplusAccounts(List<SurplusAccountDto> surplus, Collection<Long> confirmedUserIds, Long adminId, String ipAddress) {
        int deletedCount = 0;
        for (SurplusAccountDto account : surplus) {
            // staff.user_id là NOT NULL + ON DELETE CASCADE: xóa tài khoản sẽ mất cả hồ sơ nhân viên nên bỏ qua
            if (!confirmedUserIds.contains(account.id()) || account.hasStaffProfile() || account.id().equals(adminId)) {
                continue;
            }
            // Giữ lại hồ sơ bệnh nhân, chỉ gỡ liên kết tài khoản
            patientRepository.findByUserId(account.id()).ifPresent(p -> {
                p.setUserId(null);
                patientRepository.saveAndFlush(p);
            });
            userRepository.deleteById(account.id());
            auditLogRepository.save(new AuditLog(adminId, "DELETE_USER", "users", String.valueOf(account.id()),
                    "{\"username\":\"" + account.username() + "\",\"reason\":\"Không có trên Keycloak\"}", ipAddress));
            deletedCount++;
        }
        return deletedCount;
    }

    /**
     * Khóa (không xóa) các tài khoản từng có trên Keycloak nhưng nay không còn.
     * Không xóa vì users liên kết ON DELETE CASCADE tới staff, kéo theo hồ sơ nhân viên, lịch trực, chấm công...
     * Tài khoản chỉ tạo trong ứng dụng, chưa từng có trên Keycloak, không bị ảnh hưởng.
     */
    @Transactional
    public int lockAccountsDeletedFromKeycloak(Set<Long> presentUserIds) {
        List<User> activeUsers = userRepository.findAll().stream()
                .filter(u -> Boolean.TRUE.equals(u.getIsActive()))
                .collect(Collectors.toList());
        long activeAdminCount = activeUsers.stream().filter(this::isAdmin).count();

        int lockedCount = 0;
        for (User user : activeUsers) {
            String userId = String.valueOf(user.getId());
            if (presentUserIds.contains(user.getId())
                    || !auditLogRepository.existsByEntityNameAndEntityIdAndAction("users", userId, "KEYCLOAK_LOGIN")) {
                continue;
            }
            if (isAdmin(user)) {
                if (activeAdminCount <= 1) continue; // Luôn giữ lại ít nhất một quản trị viên hoạt động
                activeAdminCount--;
            }
            user.setIsActive(false);
            user.setUpdatedAt(LocalDateTime.now());
            userRepository.save(user);
            auditLogRepository.save(new AuditLog(null, "KEYCLOAK_DELETED", "users", userId,
                    "{\"reason\":\"Tài khoản đã bị xóa trên Keycloak\"}", "127.0.0.1"));
            lockedCount++;
        }
        return lockedCount;
    }

    private boolean isAdmin(User user) {
        return user.getRoles() != null && user.getRoles().stream().anyMatch(r -> "admin".equalsIgnoreCase(r.getCode()));
    }
}
