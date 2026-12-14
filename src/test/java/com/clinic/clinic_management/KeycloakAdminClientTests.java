package com.clinic.clinic_management;

import com.clinic.clinic_management.service.KeycloakAdminClient;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.*;

// Kiem tra voi Keycloak gia lap, khong can Keycloak that hay database
class KeycloakAdminClientTests {

	private final List<String> calls = new CopyOnWriteArrayList<>();
	private HttpServer server;
	private KeycloakAdminClient client;
	private int createStatus = 201;
	private int roleStatus = 200;

	@BeforeEach
	void setUp() throws Exception {
		server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		String baseUrl = "http://127.0.0.1:" + server.getAddress().getPort();
		server.createContext("/", exchange -> {
			String path = exchange.getRequestURI().getPath();
			String method = exchange.getRequestMethod();
			calls.add(method + " " + path + " " + new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
			int status = 204;
			String body = "";
			if (path.endsWith("/token")) {
				status = 200;
				body = "{\"access_token\":\"t\"}";
			} else if (method.equals("GET")) {
				status = roleStatus;
				body = "{\"id\":\"r1\",\"name\":\"doctor\"}";
			} else if (path.endsWith("/users")) {
				status = createStatus;
				exchange.getResponseHeaders().add("Location", baseUrl + "/admin/realms/clinic-realm/users/u1");
			}
			exchange.getResponseHeaders().add("Content-Type", "application/json");
			byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
			exchange.sendResponseHeaders(status, bytes.length == 0 ? -1 : bytes.length);
			if (bytes.length > 0) exchange.getResponseBody().write(bytes);
			exchange.close();
		});
		server.start();
		client = new KeycloakAdminClient(baseUrl, "admin", "p&w=1");
		loginAs("ROLE_ADMIN");
	}

	@AfterEach
	void tearDown() {
		server.stop(0);
		SecurityContextHolder.clearContext();
		if (TransactionSynchronizationManager.isSynchronizationActive()) TransactionSynchronizationManager.clearSynchronization();
	}

	private void loginAs(String authority) {
		SecurityContextHolder.getContext().setAuthentication(new TestingAuthenticationToken("u", "p", authority));
	}

	private void create(String role) {
		client.createUser("bs.moi", "bs.moi@example.com", "Nguyễn Văn Mới", "secret123", List.of(role));
	}

	private boolean called(String prefix) {
		return calls.stream().anyMatch(c -> c.startsWith(prefix));
	}

	@Test
	void createsUserWithPasswordAndRole() {
		create("doctor");
		assertTrue(calls.get(0).contains("password=p%26w%3D1"));
		String body = calls.stream().filter(c -> c.startsWith("POST /admin/realms/clinic-realm/users {")).findFirst().orElseThrow();
		assertTrue(body.contains("\"username\":\"bs.moi\"") && body.contains("\"value\":\"secret123\""));
		assertTrue(body.contains("\"firstName\":\"Nguyễn Văn\"") && body.contains("\"lastName\":\"Mới\""));
		assertTrue(called("POST /admin/realms/clinic-realm/users/u1/role-mappings/realm [{"));
		assertFalse(called("DELETE"));
	}

	@Test
	void removesUserWhenRoleAssignmentFails() {
		roleStatus = 404;
		assertThrows(IllegalArgumentException.class, () -> create("doctor"));
		assertTrue(called("DELETE /admin/realms/clinic-realm/users/u1"));
	}

	@Test
	void removesUserOnlyWhenTransactionRollsBack() {
		TransactionSynchronizationManager.initSynchronization();
		create("doctor");
		var sync = TransactionSynchronizationManager.getSynchronizations().get(0);
		sync.afterCompletion(TransactionSynchronization.STATUS_COMMITTED);
		assertFalse(called("DELETE"));
		sync.afterCompletion(TransactionSynchronization.STATUS_ROLLED_BACK);
		assertTrue(called("DELETE /admin/realms/clinic-realm/users/u1"));
	}

	@Test
	void reportsExistingUser() {
		createStatus = 409;
		var ex = assertThrows(IllegalArgumentException.class, () -> create("doctor"));
		assertTrue(ex.getMessage().contains("đã tồn tại trên Keycloak"));
	}

	@Test
	void requiresVerifiedAdminOrManager() {
		loginAs("ROLE_MANAGER");
		assertThrows(SecurityException.class, () -> create("admin"));
		loginAs("ROLE_PATIENT");
		assertThrows(SecurityException.class, () -> create("patient"));
		SecurityContextHolder.clearContext();
		assertThrows(SecurityException.class, () -> create("patient"));
		assertTrue(calls.isEmpty());
	}
}
