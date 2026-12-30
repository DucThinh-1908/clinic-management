package com.clinic.clinic_management;

import com.clinic.clinic_management.config.VaultEnvironmentPostProcessor;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.context.support.GenericApplicationContext;
import org.springframework.core.env.MapPropertySource;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** Nạp bí mật từ Vault lúc khởi động, thử với một máy chủ Vault giả; không cần Vault thật hay database. */
class VaultEnvironmentPostProcessorTests {

	private static final String SECRET_BODY = "{\"request_id\":\"r1\",\"data\":{\"data\":{"
			+ "\"DB_PASSWORD\":\"p\\\"w\\u0026x}y\\\\z\",\"SMTP_PASSWORD\":\"abcd efgh\",\"SMTP_USER\":\"\"},"
			+ "\"metadata\":{\"version\":3,\"destroyed\":false}},\"warnings\":null}";

	private HttpServer server;
	private final List<String> calls = new ArrayList<>();
	private String loginBody;

	@BeforeEach
	void start() throws Exception {
		server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		server.createContext("/v1/auth/approle/login", ex -> {
			loginBody = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
			calls.add("login");
			boolean ok = loginBody.contains("\"role-1\"") && loginBody.contains("\"secret-1\"");
			respond(ex, ok ? 200 : 400, ok ? "{\"auth\":{\"client_token\":\"app-token\",\"policies\":[\"clinic-app\"]}}" : "{\"errors\":[\"invalid\"]}");
		});
		server.createContext("/v1/secret/data/clinic-management", ex -> {
			String token = ex.getRequestHeaders().getFirst("X-Vault-Token");
			calls.add("read:" + token);
			boolean ok = "app-token".equals(token) || "dev-token".equals(token);
			respond(ex, ok ? 200 : 403, ok ? SECRET_BODY : "{\"errors\":[\"permission denied\"]}");
		});
		server.start();
	}

	@AfterEach
	void stop() {
		server.stop(0);
	}

	private static void respond(com.sun.net.httpserver.HttpExchange ex, int status, String body) throws java.io.IOException {
		byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
		ex.sendResponseHeaders(status, bytes.length);
		ex.getResponseBody().write(bytes);
		ex.close();
	}

	private GenericApplicationContext contextWith(Map<String, Object> props) {
		GenericApplicationContext ctx = new GenericApplicationContext();
		Map<String, Object> all = new HashMap<>(props);
		all.putIfAbsent("vault.uri", "http://127.0.0.1:" + server.getAddress().getPort());
		ctx.getEnvironment().getPropertySources().addFirst(new MapPropertySource("test", all));
		return ctx;
	}

	@Test
	void appRoleLoginLoadsEverySecretAndDecodesEscapes(@TempDir Path dir) throws Exception {
		Files.writeString(dir.resolve("role_id"), "role-1\n");
		Files.writeString(dir.resolve("secret_id"), "secret-1\n");
		GenericApplicationContext ctx = contextWith(Map.of(
				"vault.role-id-file", dir.resolve("role_id").toString(),
				"vault.secret-id-file", dir.resolve("secret_id").toString(),
				"vault.token", "should-not-be-used",
				"vault.required", "true",
				"DB_PASSWORD", "from-environment"));

		new VaultEnvironmentPostProcessor().initialize(ctx);

		assertEquals(List.of("login", "read:app-token"), calls);
		// Giá trị từ Vault thắng biến môi trường, và các ký tự thoát của JSON được giải mã đúng
		assertEquals("p\"w&x}y\\z", ctx.getEnvironment().getProperty("DB_PASSWORD"));
		assertEquals("abcd efgh", ctx.getEnvironment().getProperty("SMTP_PASSWORD"));
		assertEquals("", ctx.getEnvironment().getProperty("SMTP_USER"));
	}

	@Test
	void plainTokenIsUsedWhenAppRoleIsNotConfigured() {
		GenericApplicationContext ctx = contextWith(Map.of("vault.token", "dev-token"));

		new VaultEnvironmentPostProcessor().initialize(ctx);

		assertEquals(List.of("read:dev-token"), calls);
		assertEquals("abcd efgh", ctx.getEnvironment().getProperty("SMTP_PASSWORD"));
	}

	@Test
	void failureFallsBackWhenNotRequired() {
		GenericApplicationContext ctx = contextWith(Map.of("vault.token", "wrong-token", "DB_PASSWORD", "from-environment"));

		assertDoesNotThrow(() -> new VaultEnvironmentPostProcessor().initialize(ctx));
		assertEquals("from-environment", ctx.getEnvironment().getProperty("DB_PASSWORD"));
	}

	@Test
	void failureStopsStartupWhenRequired(@TempDir Path dir) throws Exception {
		Files.writeString(dir.resolve("role_id"), "role-1");
		Files.writeString(dir.resolve("secret_id"), "revoked");
		GenericApplicationContext rejected = contextWith(Map.of(
				"vault.role-id-file", dir.resolve("role_id").toString(),
				"vault.secret-id-file", dir.resolve("secret_id").toString(),
				"vault.required", "true"));
		assertThrows(IllegalStateException.class, () -> new VaultEnvironmentPostProcessor().initialize(rejected));

		GenericApplicationContext missingFiles = contextWith(Map.of(
				"vault.role-id-file", dir.resolve("absent").toString(),
				"vault.secret-id-file", dir.resolve("absent").toString(),
				"vault.required", "true"));
		assertThrows(IllegalStateException.class, () -> new VaultEnvironmentPostProcessor().initialize(missingFiles));

		GenericApplicationContext unreachable = contextWith(Map.of(
				"vault.uri", "http://127.0.0.1:1", "vault.token", "dev-token", "vault.required", "true"));
		assertThrows(IllegalStateException.class, () -> new VaultEnvironmentPostProcessor().initialize(unreachable));
	}
}
