package com.clinic.clinic_management.service;

import org.springframework.beans.factory.annotation.Value;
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
 * Tạo tài khoản trên Keycloak song song với tài khoản nội bộ để hai bên luôn khớp nhau.
 */
@Component
public class KeycloakAdminClient {

    private static final Set<String> CREATOR_AUTHORITIES = Set.of("ROLE_ADMIN", "ROLE_MANAGER", "USER_CREATE");

    private final RestClient restClient;
    private final String adminUser;
    private final String adminPassword;

    public KeycloakAdminClient(
            @Value("${keycloak.server-url:http://localhost:8081}") String serverUrl,
            @Value("${keycloak.admin.username:admin}") String adminUser,
            @Value("${keycloak.admin.password:admin_password}") String adminPassword) {
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(Duration.ofSeconds(5));
        requestFactory.setReadTimeout(Duration.ofSeconds(10));
        this.restClient = RestClient.builder().baseUrl(serverUrl).requestFactory(requestFactory).build();
        this.adminUser = adminUser;
        this.adminPassword = adminPassword;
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

            ResponseEntity<Void> created = restClient.post().uri("/admin/realms/clinic-realm/users")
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
            roles.add(restClient.get().uri("/admin/realms/clinic-realm/roles/{code}", code)
                    .headers(h -> h.setBearerAuth(token))
                    .retrieve().body(Map.class));
        }
        restClient.post().uri("/admin/realms/clinic-realm/users/{id}/role-mappings/realm", userId)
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
            restClient.delete().uri("/admin/realms/clinic-realm/users/{id}", userId)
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
