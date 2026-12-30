package com.clinic.clinic_management.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.time.Duration;
import java.util.*;
import java.util.stream.Collectors;

/**
 * Giữ Keycloak khớp với tài khoản nội bộ: tạo tài khoản, gán vai trò, sửa quyền của vai trò, khóa và mở khóa.
 * Quyền thật của người dùng lấy từ token do Keycloak cấp, nên mọi thay đổi phân quyền phải được ghi sang đây.
 */
@Component
public class KeycloakAdminClient {

    private static final Set<String> CREATOR_AUTHORITIES = Set.of("ROLE_ADMIN", "ROLE_MANAGER", "USER_CREATE");

    private final RestClient restClient;
    private final String adminUser;
    private final String adminPassword;
    /** Đường dẫn quản trị của realm trên Keycloak */
    private final String realmPath;
    private static final String FRONTEND_CLIENT_ID = "clinic-frontend";

    public KeycloakAdminClient(
            @Value("${keycloak.server-url:http://localhost:8081}") String serverUrl,
            @Value("${keycloak.admin.username:admin}") String adminUser,
            @Value("${keycloak.admin.password:admin_password}") String adminPassword,
            @Value("${keycloak.realm:clinic-realm}") String realm) {
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(Duration.ofSeconds(5));
        requestFactory.setReadTimeout(Duration.ofSeconds(10));
        this.restClient = RestClient.builder().baseUrl(serverUrl).requestFactory(requestFactory).build();
        this.adminUser = adminUser;
        this.adminPassword = adminPassword;
        this.realmPath = "/admin/realms/" + realm;
    }

    /**
     * Tạo tài khoản kèm mật khẩu và vai trò. Nếu transaction hiện tại bị rollback thì tài khoản Keycloak cũng được gỡ bỏ.
     */
    public void createUser(String username, String email, String fullName, String password, Collection<String> roleCodes) {
        requireVerifiedCreator(roleCodes);
        try {
            String token = fetchAdminToken();

            Map<String, Object> body = new HashMap<>();
            body.put("username", username);
            body.put("enabled", true);
            body.put("credentials", List.of(Map.of("type", "password", "value", password, "temporary", false)));
            if (email != null && !email.isBlank()) {
                body.put("email", email);
                body.put("emailVerified", true);
            }
            // Tên người Việt: từ cuối là tên, phần trước là họ và tên đệm
            String name = fullName != null && !fullName.isBlank() ? fullName.trim() : username;
            int lastSpace = name.lastIndexOf(' ');
            body.put("firstName", lastSpace > 0 ? name.substring(0, lastSpace) : name);
            body.put("lastName", lastSpace > 0 ? name.substring(lastSpace + 1) : name);

            ResponseEntity<Void> created = restClient.post().uri(realmPath + "/users")
                    .headers(h -> h.setBearerAuth(token))
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(body)
                    .retrieve().toBodilessEntity();
            String path = Objects.requireNonNull(created.getHeaders().getLocation()).getPath();
            String userId = path.substring(path.lastIndexOf('/') + 1);

            try {
                assignRoles(token, userId, roleCodes);
            } catch (RuntimeException e) {
                deleteUserQuietly(userId);
                throw e;
            }
            deleteIfTransactionRollsBack(userId);
        } catch (HttpClientErrorException.Conflict e) {
            throw new IllegalArgumentException("Tên đăng nhập hoặc email đã tồn tại trên Keycloak. Hãy bấm \"Đồng bộ tài khoản\" để lấy tài khoản đó về.");
        } catch (HttpClientErrorException.BadRequest e) {
            throw new IllegalArgumentException("Keycloak từ chối thông tin tài khoản: " + e.getResponseBodyAsString());
        } catch (RestClientException e) {
            throw new IllegalArgumentException("Không tạo được tài khoản trên Keycloak nên chưa lưu gì. Vui lòng kiểm tra Keycloak và thử lại.");
        }
    }

    /**
     * Đặt vai trò của một tài khoản trên Keycloak cho khớp với danh sách mới. Chỉ thêm bớt các vai trò của ứng dụng
     * (managedRoleCodes); vai trò mặc định của Keycloak được giữ nguyên.
     */
    public void setUserRoles(String username, String email, Collection<String> roleCodes, Collection<String> managedRoleCodes) {
        try {
            String token = fetchAdminToken();
            String userId = findUserId(token, username, email);
            if (userId == null) {
                throw new IllegalArgumentException("Tài khoản \"" + username + "\" chưa có trên Keycloak nên chưa đổi được vai trò. "
                        + "Hãy bấm \"Đồng bộ tài khoản\" hoặc tạo lại tài khoản này.");
            }
            Set<String> wanted = lower(roleCodes);
            Set<String> managed = lower(managedRoleCodes);
            List<Map<String, Object>> current = listOfMaps(restClient.get()
                    .uri(realmPath + "/users/{id}/role-mappings/realm", userId)
                    .headers(h -> h.setBearerAuth(token)).retrieve().body(List.class));

            List<Map<String, Object>> toRemove = new ArrayList<>();
            Set<String> have = new HashSet<>();
            for (Map<String, Object> role : current) {
                String name = String.valueOf(role.get("name")).toLowerCase();
                have.add(name);
                if (managed.contains(name) && !wanted.contains(name)) toRemove.add(role);
            }
            List<Map<String, Object>> toAdd = new ArrayList<>();
            for (String code : wanted) {
                if (!have.contains(code)) toAdd.add(realmRole(token, code));
            }
            if (!toAdd.isEmpty()) send(HttpMethod.POST, token, toAdd, realmPath + "/users/{id}/role-mappings/realm", userId);
            if (!toRemove.isEmpty()) send(HttpMethod.DELETE, token, toRemove, realmPath + "/users/{id}/role-mappings/realm", userId);
        } catch (RestClientException e) {
            throw new IllegalArgumentException("Không ghi được vai trò sang Keycloak nên chưa lưu gì. Vui lòng kiểm tra Keycloak và thử lại.");
        }
    }

    /**
     * Đặt các quyền (client role của clinic-frontend) gắn với một vai trò trên Keycloak cho khớp với danh sách mới.
     * Chỉ thêm bớt các quyền của ứng dụng (managedPermissionCodes).
     */
    public void setRolePermissions(String roleCode, Collection<String> permissionCodes, Collection<String> managedPermissionCodes) {
        try {
            String token = fetchAdminToken();
            List<Map<String, Object>> clients = listOfMaps(restClient.get()
                    .uri(realmPath + "/clients?clientId={clientId}", FRONTEND_CLIENT_ID)
                    .headers(h -> h.setBearerAuth(token)).retrieve().body(List.class));
            if (clients.isEmpty()) {
                throw new IllegalArgumentException("Keycloak chưa có client " + FRONTEND_CLIENT_ID + " nên chưa đổi được quyền.");
            }
            String clientUuid = String.valueOf(clients.get(0).get("id"));
            String role = roleCode.toLowerCase();
            Set<String> wanted = upper(permissionCodes);
            Set<String> managed = upper(managedPermissionCodes);
            List<Map<String, Object>> current = listOfMaps(restClient.get()
                    .uri(realmPath + "/roles/{role}/composites/clients/{client}", role, clientUuid)
                    .headers(h -> h.setBearerAuth(token)).retrieve().body(List.class));

            List<Map<String, Object>> toRemove = new ArrayList<>();
            Set<String> have = new HashSet<>();
            for (Map<String, Object> perm : current) {
                String name = String.valueOf(perm.get("name")).toUpperCase();
                have.add(name);
                if (managed.contains(name) && !wanted.contains(name)) toRemove.add(perm);
            }
            List<Map<String, Object>> toAdd = new ArrayList<>();
            for (String code : wanted) {
                if (have.contains(code)) continue;
                Map<?, ?> perm = restClient.get().uri(realmPath + "/clients/{client}/roles/{name}", clientUuid, code)
                        .headers(h -> h.setBearerAuth(token)).retrieve().body(Map.class);
                toAdd.add(asStringMap(perm));
            }
            if (!toAdd.isEmpty()) send(HttpMethod.POST, token, toAdd, realmPath + "/roles/{role}/composites", role);
            if (!toRemove.isEmpty()) send(HttpMethod.DELETE, token, toRemove, realmPath + "/roles/{role}/composites", role);
        } catch (HttpClientErrorException.NotFound e) {
            throw new IllegalArgumentException("Keycloak chưa có vai trò hoặc quyền tương ứng nên chưa đổi được. Hãy chạy lại script cài đặt Keycloak.");
        } catch (RestClientException e) {
            throw new IllegalArgumentException("Không ghi được quyền sang Keycloak nên chưa lưu gì. Vui lòng kiểm tra Keycloak và thử lại.");
        }
    }

    /**
     * Khóa hoặc mở khóa tài khoản trên Keycloak; khi khóa thì đăng xuất mọi phiên đang mở.
     * Tài khoản chỉ có trong database nội bộ (chưa có trên Keycloak) được bỏ qua.
     */
    public void setUserEnabled(String username, String email, boolean enabled) {
        try {
            String token = fetchAdminToken();
            String userId = findUserId(token, username, email);
            if (userId == null) return;
            Map<String, Object> user = asStringMap(restClient.get().uri(realmPath + "/users/{id}", userId)
                    .headers(h -> h.setBearerAuth(token)).retrieve().body(Map.class));
            user.put("enabled", enabled);
            send(HttpMethod.PUT, token, user, realmPath + "/users/{id}", userId);
            if (!enabled) {
                restClient.post().uri(realmPath + "/users/{id}/logout", userId)
                        .headers(h -> h.setBearerAuth(token)).retrieve().toBodilessEntity();
            }
        } catch (RestClientException e) {
            throw new IllegalArgumentException("Không ghi được trạng thái khóa sang Keycloak nên chưa lưu gì. Vui lòng kiểm tra Keycloak và thử lại.");
        }
    }

    /** Tìm theo tên đăng nhập, rồi theo email (tài khoản đăng nhập bằng Google dùng email làm tên đăng nhập). */
    private String findUserId(String token, String username, String email) {
        for (String[] query : new String[][]{{"username", username}, {"email", email}}) {
            if (query[1] == null || query[1].isBlank()) continue;
            List<Map<String, Object>> found = listOfMaps(restClient.get()
                    .uri(realmPath + "/users?" + query[0] + "={value}&exact=true", query[1])
                    .headers(h -> h.setBearerAuth(token)).retrieve().body(List.class));
            if (!found.isEmpty()) return String.valueOf(found.get(0).get("id"));
        }
        return null;
    }

    private Map<String, Object> realmRole(String token, String code) {
        try {
            return asStringMap(restClient.get().uri(realmPath + "/roles/{code}", code)
                    .headers(h -> h.setBearerAuth(token)).retrieve().body(Map.class));
        } catch (HttpClientErrorException.NotFound e) {
            throw new IllegalArgumentException("Keycloak chưa có vai trò \"" + code + "\". Hãy chạy lại script cài đặt Keycloak.");
        }
    }

    private void send(HttpMethod method, String token, Object body, String uri, Object... vars) {
        restClient.method(method).uri(uri, vars)
                .headers(h -> h.setBearerAuth(token))
                .contentType(MediaType.APPLICATION_JSON)
                .body(body)
                .retrieve().toBodilessEntity();
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> listOfMaps(List<?> raw) {
        return raw == null ? List.of() : (List<Map<String, Object>>) raw;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> asStringMap(Map<?, ?> raw) {
        return new HashMap<>((Map<String, Object>) Objects.requireNonNull(raw));
    }

    private static Set<String> lower(Collection<String> values) {
        return values == null ? Set.of() : values.stream().filter(Objects::nonNull).map(v -> v.trim().toLowerCase()).collect(Collectors.toSet());
    }

    private static Set<String> upper(Collection<String> values) {
        return values == null ? Set.of() : values.stream().filter(Objects::nonNull).map(v -> v.trim().toUpperCase()).collect(Collectors.toSet());
    }

    /**
     * Tài khoản Keycloak đăng nhập được thật nên chỉ tin vai trò trong JWT đã xác thực, không tin adminId do trình duyệt gửi lên.
     */
    private void requireVerifiedCreator(Collection<String> roleCodes) {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        Set<String> authorities = auth == null ? Set.of() : auth.getAuthorities().stream()
                .map(GrantedAuthority::getAuthority)
                .collect(Collectors.toSet());
        if (Collections.disjoint(authorities, CREATOR_AUTHORITIES)) {
            throw new SecurityException("Bạn cần đăng nhập bằng tài khoản quản trị hoặc quản lý để tạo tài khoản. Hãy tải lại trang nếu phiên đã hết hạn.");
        }
        if (roleCodes.contains("admin") && !authorities.contains("ROLE_ADMIN")) {
            throw new SecurityException("Chỉ quản trị hệ thống mới được tạo tài khoản quản trị.");
        }
    }

    private void assignRoles(String token, String userId, Collection<String> roleCodes) {
        List<Object> roles = new ArrayList<>();
        for (String code : roleCodes) {
            roles.add(restClient.get().uri(realmPath + "/roles/{code}", code)
                    .headers(h -> h.setBearerAuth(token))
                    .retrieve().body(Map.class));
        }
        restClient.post().uri(realmPath + "/users/{id}/role-mappings/realm", userId)
                .headers(h -> h.setBearerAuth(token))
                .contentType(MediaType.APPLICATION_JSON)
                .body(roles)
                .retrieve().toBodilessEntity();
    }

    private void deleteIfTransactionRollsBack(String userId) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) return;
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCompletion(int status) {
                if (status == STATUS_ROLLED_BACK) deleteUserQuietly(userId);
            }
        });
    }

    private void deleteUserQuietly(String userId) {
        try {
            String token = fetchAdminToken();
            restClient.delete().uri(realmPath + "/users/{id}", userId)
                    .headers(h -> h.setBearerAuth(token))
                    .retrieve().toBodilessEntity();
        } catch (RuntimeException e) {
            System.err.println("Không gỡ được tài khoản Keycloak " + userId + ": " + e.getMessage());
        }
    }

    private String fetchAdminToken() {
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("grant_type", "password");
        form.add("client_id", "admin-cli");
        form.add("username", adminUser);
        form.add("password", adminPassword);
        Map<?, ?> response = restClient.post().uri("/realms/master/protocol/openid-connect/token")
                .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .body(form)
                .retrieve().body(Map.class);
        return String.valueOf(Objects.requireNonNull(response).get("access_token"));
    }
}
