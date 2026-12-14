package com.clinic.clinic_management;

import com.clinic.clinic_management.entity.Invoice;
import com.clinic.clinic_management.entity.User;
import com.clinic.clinic_management.repository.InvoiceRepository;
import com.clinic.clinic_management.repository.PatientRepository;
import com.clinic.clinic_management.repository.UserRepository;
import com.clinic.clinic_management.service.KeycloakAdminClient;
import jakarta.servlet.Filter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/** Hủy / hoàn tiền hóa đơn qua HTTP với tài khoản thu ngân. Dữ liệu được rollback sau mỗi test. */
@SpringBootTest
@Transactional
class InvoiceCancelTests {

	@MockitoBean
	private KeycloakAdminClient keycloakAdminClient;
	@MockitoBean
	private JwtDecoder jwtDecoder;
	@Autowired
	private WebApplicationContext context;
	@Autowired
	private UserRepository userRepository;
	@Autowired
	private PatientRepository patientRepository;
	@Autowired
	private InvoiceRepository invoiceRepository;

	private MockMvc mvc;

	@BeforeEach
	void setUp() {
		User cashier = new User();
		cashier.setUsername("huyhoadon_test");
		cashier.setEmail("huyhoadon@testclinic.vn");
		cashier.setPasswordHash("x");
		cashier.setIsActive(true);
		userRepository.saveAndFlush(cashier);
		when(jwtDecoder.decode(anyString())).thenReturn(Jwt.withTokenValue("t").header("alg", "none")
				.claim("email", "huyhoadon@testclinic.vn").claim("preferred_username", "huyhoadon_test")
				.claim("realm_access", Map.of("roles", List.of("cashier"))).build());
		mvc = MockMvcBuilders.webAppContextSetup(context).addFilters(context.getBean("springSecurityFilterChain", Filter.class)).build();
	}

	private Invoice invoice(String status, String note) {
		Invoice invoice = new Invoice();
		invoice.setInvoiceCode("HD-HUY-" + status);
		invoice.setPatientId(patientRepository.findAll().get(0).getId());
		invoice.setFinalAmount(new BigDecimal("200000"));
		invoice.setStatus(status);
		invoice.setNote(note);
		return invoiceRepository.saveAndFlush(invoice);
	}

	private String send(int status, String path, String body) throws Exception {
		var response = mvc.perform(post("/api/billing" + path).header("Authorization", "Bearer t")
				.contentType(MediaType.APPLICATION_JSON).content(body)).andReturn().getResponse();
		String text = response.getContentAsString(StandardCharsets.UTF_8);
		assertEquals(status, response.getStatus(), text);
		return text;
	}

	@Test
	void cancelUnpaidInvoiceThenExplainsWhyItCannotBeRepeated() throws Exception {
		// Ghi chú cũ đã gần đầy cột vẫn phải hủy được
		Invoice invoice = invoice("UNPAID", "x".repeat(250));
		String body = "{\"invoiceId\":" + invoice.getId() + ",\"reason\":\"Nhập sai dịch vụ\"}";
		assertTrue(send(200, "/refund", body).contains("CANCELLED"));
		invoiceRepository.flush();
		String note = invoiceRepository.findById(invoice.getId()).orElseThrow().getNote();
		assertTrue(note.length() <= 255 && note.endsWith("Nhập sai dịch vụ"), note);

		assertTrue(send(400, "/refund", body).contains("đã được hủy trước đó"));
		assertTrue(send(400, "/payments", "{\"invoiceId\":" + invoice.getId() + "}").contains("không thể thu tiền"));
		assertTrue(send(400, "/invoices/" + invoice.getId() + "/discount", "{\"discountAmount\":1000}").contains("không thể thay đổi"));
	}

	@Test
	void refundPaidInvoiceAndRejectInvalidReason() throws Exception {
		Invoice invoice = invoice("PAID", null);
		String prefix = "{\"invoiceId\":" + invoice.getId() + ",\"reason\":\"";
		assertTrue(send(400, "/refund", prefix + " \"}").contains("Bắt buộc phải nhập lý do"));
		assertTrue(send(400, "/refund", prefix + "x".repeat(151) + "\"}").contains("tối đa 150"));
		assertTrue(send(200, "/refund", prefix + "x".repeat(150) + "\"}").contains("REFUNDED"));
		invoiceRepository.flush();
		assertTrue(send(400, "/refund", prefix + "lần 2\"}").contains("đã được hoàn tiền trước đó"));
	}
}
