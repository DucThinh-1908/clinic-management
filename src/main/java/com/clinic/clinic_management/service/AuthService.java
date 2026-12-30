package com.clinic.clinic_management.service;

import com.clinic.clinic_management.dto.AuthDtos.*;
import com.clinic.clinic_management.entity.AuditLog;
import com.clinic.clinic_management.entity.Permission;
import com.clinic.clinic_management.entity.Role;
import com.clinic.clinic_management.entity.User;
import com.clinic.clinic_management.repository.AuditLogRepository;
import com.clinic.clinic_management.repository.PatientRepository;
import com.clinic.clinic_management.repository.PermissionRepository;
import com.clinic.clinic_management.repository.RoleRepository;
import com.clinic.clinic_management.repository.UserRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.authentication.LockedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Collectors;

@Service
public class AuthService {

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private RoleRepository roleRepository;

    @Autowired
    private PermissionRepository permissionRepository;

    @Autowired
    private AuditLogRepository auditLogRepository;

    @Autowired
    private PatientRepository patientRepository;

    @org.springframework.beans.factory.annotation.Value("${keycloak.server-url:http://localhost:8081}")
    private String keycloakServerUrl;

    @org.springframework.beans.factory.annotation.Value("${keycloak.admin.username:admin}")
    private String keycloakAdminUser;

    @org.springframework.beans.factory.annotation.Value("${keycloak.admin.password:admin_password}")
    private String keycloakAdminPassword;

    private static final String KEYCLOAK_MANAGED_PASSWORD = "OAUTH2_KEYCLOAK_MANAGED";

    @Transactional
    public boolean logout(Long userId, String ipAddress) {
        if (userId != null) {
            AuditLog log = new AuditLog(userId, "LOGOUT", "users", String.valueOf(userId), "{\"status\":\"LOGGED_OUT\"}", ipAddress);
            auditLogRepository.save(log);
        }
        return true;
    }

    public UserSummary toUserSummary(User user) {
        UserSummary summary = new UserSummary();
        summary.setId(user.getId());
        summary.setUsername(user.getUsername());
        summary.setEmail(user.getEmail());
        summary.setPhone(user.getPhone());
        summary.setAvatarUrl(user.getAvatarUrl());
        summary.setIsActive(user.getIsActive());
        summary.setLastLoginAt(user.getLastLoginAt());

        Set<String> roleCodes = user.getRoles().stream().map(Role::getCode).collect(Collectors.toSet());
        summary.setRoles(roleCodes);

        Set<String> permissionCodes = new HashSet<>();
        for (Role role : user.getRoles()) {
            if (role.getPermissions() != null) {
                role.getPermissions().forEach(p -> permissionCodes.add(p.getCode()));
            }
        }
        summary.setPermissions(permissionCodes);
        return summary;
    }

    /**
     * Vai trò và quyền của người đang thao tác. Với request HTTP chỉ tin JWT đã xác thực (chưa đăng nhập thì không có quyền gì),
     * không tin userId do trình duyệt gửi lên. Chỉ tra theo userId khi gọi nội bộ, không qua HTTP.
     */
    private Set<String> getActorAuthorities(Long userId) {
        Set<String> authorities = new HashSet<>();
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null) {
            auth.getAuthorities().forEach(a -> authorities.add(a.getAuthority().toUpperCase()));
            return authorities;
        }
        if (userId != null) {
            userRepository.findById(userId).map(User::getRoles).orElse(Set.of()).forEach(role -> {
                authorities.add("ROLE_" + role.getCode().toUpperCase());
                if (role.getPermissions() != null) {
                    role.getPermissions().forEach(p -> authorities.add(p.getCode().toUpperCase()));
                }
            });
        }
        return authorities;
    }

    private void requireAny(Long userId, String... allowed) {
        if (Collections.disjoint(getActorAuthorities(userId), Set.of(allowed))) {
            throw new SecurityException("Truy cập bị từ chối: Tài khoản của bạn không có quyền thực hiện chức năng này.");
        }
    }

    /** userId chỉ dùng khi gọi nội bộ; với request HTTP quyền luôn lấy từ JWT đã xác thực */
    public boolean hasAnyAuthority(Long userId, String... allowed) {
        return !Collections.disjoint(getActorAuthorities(userId), Set.of(allowed));
    }

    /** Request hiện tại có JWT hợp lệ của một tài khoản nội bộ đang hoạt động */
    public boolean isSignedIn() {
        return findVerifiedUser().isPresent();
    }

    public boolean isAdmin(Long userId) {
        return getActorAuthorities(userId).contains("ROLE_ADMIN");
    }

    public boolean isAdminOrManager(Long userId) {
        return !Collections.disjoint(getActorAuthorities(userId), Set.of("ROLE_ADMIN", "ROLE_MANAGER"));
    }

    /** Chỉ quản trị hệ thống hoặc quản lý phòng khám (nhân sự, khoa phòng, lịch trực...) */
    public void validateAdminOrManager(Long userId) {
        requireAny(userId, "ROLE_ADMIN", "ROLE_MANAGER");
    }

    /** Quản trị, quản lý hoặc người được cấp đúng quyền của thao tác */
    public void validatePermission(Long userId, String permission) {
        requireAny(userId, "ROLE_ADMIN", "ROLE_MANAGER", permission);
    }

    /** Phân quyền: quản lý phòng khám không được tự ý gán vai trò */
    public void validateRoleAdministration(Long userId) {
        requireAny(userId, "ROLE_ADMIN", "ROLE_ASSIGN", "ROLE_MANAGE");
    }

    /** Xem danh mục vai trò: người phân quyền và người được tạo tài khoản */
    public void validateRoleCatalogAccess(Long userId) {
        requireAny(userId, "ROLE_ADMIN", "ROLE_MANAGER", "ROLE_ASSIGN", "ROLE_MANAGE", "USER_CREATE");
    }

    /**
     * ID người thao tác để ghi nhật ký và kiểm tra ràng buộc: lấy từ JWT, bỏ qua ID do trình duyệt gửi lên
     */
    public Long resolveActorId(Long requestedId) {
        if (SecurityContextHolder.getContext().getAuthentication() == null) return requestedId;
        return getVerifiedUser().getId();
    }

    /**
     * Tìm tài khoản nội bộ ứng với tài khoản Keycloak. Ưu tiên email vì username nội bộ là tên hiển thị, người dùng đổi được;
     * so khớp không phân biệt hoa thường để không tạo trùng tài khoản.
     */
    private Optional<User> findUserForKeycloak(String cleanUsername, String cleanEmail) {
        if (cleanEmail != null) {
            Optional<User> byEmail = userRepository.findFirstByEmailIgnoreCase(cleanEmail);
            if (byEmail.isPresent()) return byEmail;
        }
        // Keycloak luôn lưu username bằng chữ thường
        return userRepository.findFirstByUsernameIgnoreCase(cleanUsername);
    }

    /**
     * Tài khoản nội bộ ứng với JWT đã xác thực của request hiện tại, không dựa vào userId do trình duyệt gửi lên
     */
    public User getVerifiedUser() {
        return findVerifiedUser().orElseThrow(() ->
                new SecurityException("Phiên đăng nhập không hợp lệ hoặc đã hết hạn. Vui lòng đăng nhập lại."));
    }

    private Optional<User> findVerifiedUser() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth instanceof org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken jwtAuth) {
            String email = jwtAuth.getToken().getClaimAsString("email");
            return findUserForKeycloak(jwtAuth.getName(), email != null && !email.isBlank() ? email.trim() : null)
                    .filter(user -> !Boolean.FALSE.equals(user.getIsActive()));
        }
        return Optional.empty();
    }

    /**
     * Đồng bộ tài khoản khi đăng nhập: username, email, vai trò và quyền đều lấy từ JWT đã xác thực,
     * không nhận từ nội dung trình duyệt gửi lên
     */
    @Transactional
    public LoginResponse loginVerifiedKeycloakUser(String ipAddress) {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (!(auth instanceof org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken jwtAuth)) {
            throw new SecurityException("Phiên đăng nhập không hợp lệ hoặc đã hết hạn. Vui lòng đăng nhập lại.");
        }
        org.springframework.security.oauth2.jwt.Jwt jwt = jwtAuth.getToken();
        Set<String> permissions = new HashSet<>();
        if (jwt.getClaims().get("permissions") instanceof Collection<?> direct) {
            direct.forEach(p -> permissions.add(String.valueOf(p)));
        } else if (jwt.getClaims().get("resource_access") instanceof Map<?, ?> clients) {
            permissions.addAll(roleNames(clients.get("clinic-frontend")));
        }
        return loginKeycloakUser(jwtAuth.getName(), jwt.getClaimAsString("email"), jwt.getClaimAsString("name"),
                roleNames(jwt.getClaims().get("realm_access")), permissions, ipAddress);
    }

    private static Set<String> roleNames(Object access) {
        Set<String> names = new HashSet<>();
        if (access instanceof Map<?, ?> map && map.get("roles") instanceof Collection<?> roles) {
            roles.forEach(role -> names.add(String.valueOf(role)));
        }
        return names;
    }

    /**
     * Đăng nhập qua Keycloak / Google: từ chối tài khoản đã bị khóa rồi mới đồng bộ thông tin
     */
    @Transactional
    public LoginResponse loginKeycloakUser(String username, String email, String fullName, Set<String> keycloakRoles, Set<String> keycloakPermissions, String ipAddress) {
        if (username != null && !username.isBlank()) {
            String cleanEmail = (email != null && !email.isBlank()) ? email.trim() : null;
            findUserForKeycloak(username.trim(), cleanEmail)
                    .filter(u -> Boolean.FALSE.equals(u.getIsActive()))
                    .ifPresent(u -> {
                        throw new LockedException("Tài khoản của bạn đã bị khóa. Vui lòng liên hệ quản trị viên để được hỗ trợ.");
                    });
        }
        return syncKeycloakUser(username, email, fullName, keycloakRoles, keycloakPermissions, ipAddress);
    }

    @Transactional
    public LoginResponse syncKeycloakUser(String username, String email, String fullName, Set<String> keycloakRoles, Set<String> keycloakPermissions, String ipAddress) {
        if (username == null || username.trim().isEmpty()) {
            return new LoginResponse(false, "Username từ Keycloak không hợp lệ.", null, null);
        }

        String cleanUsername = username.trim();
        String cleanEmail = (email != null && !email.trim().isEmpty()) ? email.trim() : null;

        // 1. Tìm tài khoản nội bộ tương ứng
        Optional<User> userOpt = findUserForKeycloak(cleanUsername, cleanEmail);

        User user;
        if (userOpt.isPresent()) {
            user = userOpt.get();
            if (cleanEmail != null) {
                user.setEmail(cleanEmail); // Email theo Keycloak
            }
        } else {
            // 2. Nếu chưa có, tự động tạo mới người dùng nội bộ (Just-In-Time Provisioning)
            user = new User();
            user.setUsername(cleanUsername);
            user.setPasswordHash(KEYCLOAK_MANAGED_PASSWORD); // Mật khẩu do Keycloak quản lý
            user.setEmail(cleanEmail);
            user.setIsActive(true);
            user.setIsVerified(true);
            user.setCreatedAt(LocalDateTime.now());
        }

        user.setUpdatedAt(LocalDateTime.now());
        user.setLastLoginAt(LocalDateTime.now());

        // 3. Đồng bộ vai trò và quyền hạn từ Keycloak vào PostgreSQL (Ghi đè chính xác; mặc định gán patient cho user Google mới)
        Set<Role> roles = new HashSet<>();
        if (keycloakRoles != null) {
            for (String roleCode : keycloakRoles) {
                roleRepository.findByCode(roleCode.toLowerCase()).ifPresent(roles::add);
            }
        }
        if (roles.isEmpty()) {
            roleRepository.findByCode("patient").ifPresent(roles::add);
        }
        if (keycloakPermissions != null && !keycloakPermissions.isEmpty() && roles.size() == 1) {
            Role singleRole = roles.iterator().next();
            Set<Permission> exactPerms = new HashSet<>();
            for (String permCode : keycloakPermissions) {
                permissionRepository.findByCode(permCode.trim().toUpperCase()).ifPresent(exactPerms::add);
            }
            if (!exactPerms.isEmpty()) {
                singleRole.setPermissions(exactPerms);
                roleRepository.save(singleRole);
            }
        }
        if (user.getRoles() == null) {
            user.setRoles(new HashSet<>(roles));
        } else {
            user.getRoles().clear();
            user.getRoles().addAll(roles);
        }

        User savedUser = userRepository.save(user);

        // 4. Ghi nhật ký đăng nhập (Audit Log)
        AuditLog log = new AuditLog(savedUser.getId(), "KEYCLOAK_LOGIN", "users", String.valueOf(savedUser.getId()),
                "{\"username\":\"" + cleanUsername + "\",\"authProvider\":\"KEYCLOAK\"}", ipAddress);
        auditLogRepository.save(log);

        UserSummary summary = toUserSummary(savedUser);
        if (keycloakPermissions != null) {
            summary.setPermissions(new HashSet<>(keycloakPermissions));
        }
        return new LoginResponse(true, "Đồng bộ tài khoản thành công", null, summary);
    }

    @Transactional
    public LoginResponse updateDisplayName(Long userId, String displayName, String ipAddress) {
        if (userId == null) {
            return new LoginResponse(false, "Thiếu thông tin tài khoản.", null, null);
        }
        if (displayName == null || displayName.trim().length() < 2) {
            return new LoginResponse(false, "Tên hiển thị phải có ít nhất 2 ký tự.", null, null);
        }
        String cleanName = displayName.trim();
        if (cleanName.length() > 30) {
            return new LoginResponse(false, "Tên hiển thị tối đa 30 ký tự để hiển thị gọn gàng.", null, null);
        }
        if (cleanName.contains("@")) {
            return new LoginResponse(false, "Vui lòng nhập tên hiển thị thay vì địa chỉ email.", null, null);
        }

        Optional<User> userOpt = userRepository.findById(userId);
        if (userOpt.isEmpty()) {
            return new LoginResponse(false, "Không tìm thấy tài khoản.", null, null);
        }

        User user = userOpt.get();
        Optional<User> existingWithName = userRepository.findByUsername(cleanName);
        if (existingWithName.isPresent() && !existingWithName.get().getId().equals(userId)) {
            return new LoginResponse(false, "Tên '" + cleanName + "' đã có người sử dụng. Vui lòng chọn tên khác.", null, null);
        }

        user.setUsername(cleanName);
        user.setUpdatedAt(LocalDateTime.now());
        User saved = userRepository.save(user);

        patientRepository.findByUserId(userId).ifPresent(patient -> {
            if (patient.getFullName() == null || patient.getFullName().contains("@")) {
                patient.setFullName(cleanName);
                patientRepository.save(patient);
            }
        });

        AuditLog log = new AuditLog(saved.getId(), "UPDATE_DISPLAY_NAME", "users", String.valueOf(saved.getId()),
                "{\"displayName\":\"" + cleanName.replace("\"", "") + "\"}", ipAddress);
        auditLogRepository.save(log);

        // Đồng bộ First Name & Last Name sang Keycloak (best-effort)
        syncNameToKeycloak(saved.getEmail(), cleanName);

        return new LoginResponse(true, "Cập nhật tên hiển thị thành công!", null, toUserSummary(saved));
    }

    public void syncNameToKeycloak(String email, String fullName) {
        if (email == null || email.isBlank() || fullName == null || fullName.isBlank()) {
            return;
        }
        try {
            java.net.http.HttpClient client = java.net.http.HttpClient.newHttpClient();
            String form = "grant_type=password&client_id=admin-cli&username=" + keycloakAdminUser + "&password=" + keycloakAdminPassword;
            java.net.http.HttpRequest tokenReq = java.net.http.HttpRequest.newBuilder()
                    .uri(java.net.URI.create(keycloakServerUrl + "/realms/master/protocol/openid-connect/token"))
                    .header("Content-Type", "application/x-www-form-urlencoded")
                    .POST(java.net.http.HttpRequest.BodyPublishers.ofString(form))
                    .build();
            java.net.http.HttpResponse<String> tokenRes = client.send(tokenReq, java.net.http.HttpResponse.BodyHandlers.ofString());
            java.util.regex.Matcher tokenM = java.util.regex.Pattern.compile("\"access_token\"\\s*:\\s*\"([^\"]+)\"").matcher(tokenRes.body());
            if (!tokenM.find()) return;
            String token = tokenM.group(1);

            String encodedEmail = java.net.URLEncoder.encode(email.trim(), java.nio.charset.StandardCharsets.UTF_8);
            java.net.http.HttpRequest findReq = java.net.http.HttpRequest.newBuilder()
                    .uri(java.net.URI.create(keycloakServerUrl + "/admin/realms/clinic-realm/users?email=" + encodedEmail + "&exact=true"))
                    .header("Authorization", "Bearer " + token)
                    .GET()
                    .build();
            java.net.http.HttpResponse<String> findRes = client.send(findReq, java.net.http.HttpResponse.BodyHandlers.ofString());
            java.util.regex.Matcher idM = java.util.regex.Pattern.compile("\"id\"\\s*:\\s*\"([^\"]+)\"").matcher(findRes.body());
            if (!idM.find()) return;
            String kcUserId = idM.group(1);

            // Tách tên tiếng Việt: từ đầu là Last Name (Họ), phần còn lại là First Name (Tên đệm + Tên)
            String[] parts = fullName.trim().split("\\s+", 2);
            String lastName = parts.length > 1 ? parts[0] : "";
            String firstName = parts.length > 1 ? parts[1] : parts[0];

            String safeFirst = firstName.replace("\\", "\\\\").replace("\"", "\\\"");
            String safeLast = lastName.replace("\\", "\\\\").replace("\"", "\\\"");
            String safeEmail = email.trim().replace("\\", "\\\\").replace("\"", "\\\"");

            String updateJson = "{\"firstName\":\"" + safeFirst + "\",\"lastName\":\"" + safeLast + "\",\"email\":\"" + safeEmail + "\"}";
            java.net.http.HttpRequest putReq = java.net.http.HttpRequest.newBuilder()
                    .uri(java.net.URI.create(keycloakServerUrl + "/admin/realms/clinic-realm/users/" + kcUserId))
                    .header("Authorization", "Bearer " + token)
                    .header("Content-Type", "application/json")
                    .PUT(java.net.http.HttpRequest.BodyPublishers.ofString(updateJson))
                    .build();
            client.send(putReq, java.net.http.HttpResponse.BodyHandlers.ofString());
        } catch (Exception ex) {
            System.err.println("[Keycloak Sync Name] Không thể cập nhật tên lên Keycloak: " + ex.getMessage());
        }
    }

}
