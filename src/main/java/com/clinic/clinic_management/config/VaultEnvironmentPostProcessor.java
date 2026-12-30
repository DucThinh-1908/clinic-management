package com.clinic.clinic_management.config;

import org.springframework.context.ApplicationContextInitializer;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Nạp bí mật từ HashiCorp Vault (KV v2) trước khi ứng dụng khởi động.
 * <ul>
 *   <li>Production: đăng nhập bằng AppRole (role_id và secret_id đọc từ file), nhận token ngắn hạn chỉ-đọc.
 *       Đặt {@code vault.required=true} thì không lấy được bí mật là dừng khởi động, không âm thầm dùng cấu hình dự phòng.</li>
 *   <li>Máy phát triển: dùng {@code vault.token}; Vault không chạy thì dùng cấu hình dự phòng.</li>
 * </ul>
 */
public class VaultEnvironmentPostProcessor implements ApplicationContextInitializer<ConfigurableApplicationContext> {

    static final String PROPERTY_SOURCE_NAME = "hashicorp-vault-secrets";

    @Override
    public void initialize(ConfigurableApplicationContext applicationContext) {
        ConfigurableEnvironment env = applicationContext.getEnvironment();
        boolean required = Boolean.parseBoolean(env.getProperty("vault.required", "false"));
        long waitSeconds = parseLong(env.getProperty("vault.startup-wait-seconds", "0"));
        long deadline = System.nanoTime() + Duration.ofSeconds(Math.max(0, waitSeconds)).toNanos();

        Exception lastError = null;
        while (true) {
            try {
                Map<String, Object> secrets = loadSecrets(env);
                env.getPropertySources().addFirst(new MapPropertySource(PROPERTY_SOURCE_NAME, secrets));
                System.out.println("[HashiCorp Vault] Da nap thanh cong " + secrets.size() + " secrets tu Vault: " + secrets.keySet());
                return;
            } catch (Exception e) {
                lastError = e;
            }
            if (System.nanoTime() >= deadline) {
                break;
            }
            try {
                Thread.sleep(3000);
            } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
                break;
            }
        }

        String reason = lastError == null ? "khong ro" : lastError.getMessage();
        if (required) {
            throw new IllegalStateException("[HashiCorp Vault] Khong lay duoc bi mat tu Vault (" + reason
                    + "). vault.required=true nen ung dung dung lai.", lastError);
        }
        System.err.println("[HashiCorp Vault] Vault chua san sang (" + reason + "). Su dung cau hinh du phong.");
    }

    private Map<String, Object> loadSecrets(ConfigurableEnvironment env) throws Exception {
        String vaultUri = env.getProperty("vault.uri", "http://localhost:8200");
        String secretPath = env.getProperty("vault.secret-path", "secret/data/clinic-management");
        HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build();

        String token = resolveToken(env, client, vaultUri);

        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(vaultUri + "/v1/" + secretPath))
                .timeout(Duration.ofSeconds(5))
                .header("X-Vault-Token", token)
                .GET()
                .build();
        HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        if (response.statusCode() != 200) {
            throw new IllegalStateException("doc secret tra ve HTTP " + response.statusCode());
        }

        // KV v2: {"data": {"data": {...bí mật...}, "metadata": {...}}}
        Object data = asMap(new MiniJson(response.body()).parse()).get("data");
        Object inner = data instanceof Map<?, ?> m ? m.get("data") : null;
        if (!(inner instanceof Map<?, ?> innerMap) || innerMap.isEmpty()) {
            throw new IllegalStateException("secret rong hoac sai dinh dang");
        }
        Map<String, Object> secrets = new LinkedHashMap<>();
        for (Map.Entry<?, ?> e : innerMap.entrySet()) {
            if (e.getValue() != null) {
                secrets.put(String.valueOf(e.getKey()), String.valueOf(e.getValue()));
            }
        }
        return secrets;
    }

    /** AppRole nếu có cấu hình file role_id và secret_id; không thì dùng vault.token. */
    private String resolveToken(ConfigurableEnvironment env, HttpClient client, String vaultUri) throws Exception {
        String roleIdFile = env.getProperty("vault.role-id-file", "");
        String secretIdFile = env.getProperty("vault.secret-id-file", "");
        if (roleIdFile.isBlank() || secretIdFile.isBlank()) {
            String token = env.getProperty("vault.token", "");
            if (token.isBlank()) {
                throw new IllegalStateException("chua cau hinh AppRole hay vault.token");
            }
            return token;
        }

        String roleId = Files.readString(Path.of(roleIdFile), StandardCharsets.UTF_8).trim();
        String secretId = Files.readString(Path.of(secretIdFile), StandardCharsets.UTF_8).trim();
        String body = "{\"role_id\":\"" + MiniJson.escape(roleId) + "\",\"secret_id\":\"" + MiniJson.escape(secretId) + "\"}";
        HttpRequest login = HttpRequest.newBuilder()
                .uri(URI.create(vaultUri + "/v1/auth/approle/login"))
                .timeout(Duration.ofSeconds(5))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
                .build();
        HttpResponse<String> response = client.send(login, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        if (response.statusCode() != 200) {
            throw new IllegalStateException("dang nhap AppRole tra ve HTTP " + response.statusCode());
        }
        Object auth = asMap(new MiniJson(response.body()).parse()).get("auth");
        Object clientToken = auth instanceof Map<?, ?> m ? m.get("client_token") : null;
        if (!(clientToken instanceof String s) || s.isBlank()) {
            throw new IllegalStateException("dang nhap AppRole khong tra ve token");
        }
        return s;
    }

    private static Map<?, ?> asMap(Object o) {
        if (o instanceof Map<?, ?> m) {
            return m;
        }
        throw new IllegalStateException("phan hoi cua Vault khong phai JSON object");
    }

    private static long parseLong(String value) {
        try {
            return Long.parseLong(value.trim());
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    /** Bộ đọc JSON tối thiểu: lớp này chạy trước khi Spring sẵn sàng nên không dùng thư viện JSON của ứng dụng. */
    static final class MiniJson {
        private final String s;
        private int i;

        MiniJson(String s) {
            this.s = s;
        }

        Object parse() {
            Object v = value();
            ws();
            if (i != s.length()) {
                throw err();
            }
            return v;
        }

        private Object value() {
            ws();
            if (i >= s.length()) {
                throw err();
            }
            char c = s.charAt(i);
            if (c == '{') {
                return object();
            }
            if (c == '[') {
                return array();
            }
            if (c == '"') {
                return string();
            }
            int start = i;
            while (i < s.length() && ",}] \t\r\n".indexOf(s.charAt(i)) < 0) {
                i++;
            }
            String lit = s.substring(start, i);
            if (lit.isEmpty()) {
                throw err();
            }
            return switch (lit) {
                case "null" -> null;
                case "true" -> Boolean.TRUE;
                case "false" -> Boolean.FALSE;
                default -> lit; // số: giữ nguyên dạng chữ
            };
        }

        private Map<String, Object> object() {
            Map<String, Object> map = new LinkedHashMap<>();
            i++;
            ws();
            if (peek('}')) {
                i++;
                return map;
            }
            while (true) {
                ws();
                String key = string();
                ws();
                expect(':');
                map.put(key, value());
                ws();
                if (peek(',')) {
                    i++;
                    continue;
                }
                expect('}');
                return map;
            }
        }

        private java.util.List<Object> array() {
            java.util.List<Object> list = new java.util.ArrayList<>();
            i++;
            ws();
            if (peek(']')) {
                i++;
                return list;
            }
            while (true) {
                list.add(value());
                ws();
                if (peek(',')) {
                    i++;
                    continue;
                }
                expect(']');
                return list;
            }
        }

        private String string() {
            expect('"');
            StringBuilder sb = new StringBuilder();
            while (true) {
                if (i >= s.length()) {
                    throw err();
                }
                char c = s.charAt(i++);
                if (c == '"') {
                    return sb.toString();
                }
                if (c != '\\') {
                    sb.append(c);
                    continue;
                }
                if (i >= s.length()) {
                    throw err();
                }
                char e = s.charAt(i++);
                switch (e) {
                    case 'n' -> sb.append('\n');
                    case 't' -> sb.append('\t');
                    case 'r' -> sb.append('\r');
                    case 'b' -> sb.append('\b');
                    case 'f' -> sb.append('\f');
                    case 'u' -> {
                        if (i + 4 > s.length()) {
                            throw err();
                        }
                        sb.append((char) Integer.parseInt(s.substring(i, i + 4), 16));
                        i += 4;
                    }
                    default -> sb.append(e); // \" \\ \/
                }
            }
        }

        private void ws() {
            while (i < s.length() && Character.isWhitespace(s.charAt(i))) {
                i++;
            }
        }

        private boolean peek(char c) {
            return i < s.length() && s.charAt(i) == c;
        }

        private void expect(char c) {
            if (!peek(c)) {
                throw err();
            }
            i++;
        }

        private IllegalStateException err() {
            return new IllegalStateException("phan hoi cua Vault khong phai JSON hop le");
        }

        static String escape(String v) {
            return v.replace("\\", "\\\\").replace("\"", "\\\"");
        }
    }
}
