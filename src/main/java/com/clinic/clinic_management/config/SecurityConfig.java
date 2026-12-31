package com.clinic.clinic_management.config;

import com.clinic.clinic_management.service.AuthService;
import com.clinic.clinic_management.service.StaffAccess;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.authorization.AuthorizationManager;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.intercept.RequestAuthorizationContext;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

@Configuration
@EnableWebSecurity
@EnableMethodSecurity(prePostEnabled = true)
public class SecurityConfig {

    @Autowired
    private JwtAuthConverter jwtAuthConverter;

    @Autowired
    private AuthService authService;

    private static final String SESSION_INVALID = "Phiên đăng nhập không hợp lệ hoặc đã hết hạn. Vui lòng đăng nhập lại.";

    /** Tài khoản đang hoạt động và có ít nhất một vai trò / quyền trong danh sách */
    private AuthorizationManager<RequestAuthorizationContext> staff(String... authorities) {
        return (authentication, context) -> new AuthorizationDecision(
                authService.isSignedIn() && authService.hasAnyAuthority(null, authorities));
    }

    private static void writeError(HttpServletResponse response, int status, String message) throws IOException {
        response.setStatus(status);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.setContentType("application/json");
        response.getWriter().write("{\"success\":false,\"message\":\"" + message + "\"}");
    }

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        AuthorizationManager<RequestAuthorizationContext> signedIn =
                (authentication, context) -> new AuthorizationDecision(authService.isSignedIn());
        http
            .csrf(csrf -> csrf.disable())
            .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .authorizeHttpRequests(auth -> auth
                // Cho phép công khai trang chủ, tệp tĩnh giao diện và các API xác thực
                .requestMatchers("/", "/index.html", "/assets/**", "/favicon.ico", "/*.svg").permitAll()
                .requestMatchers(HttpMethod.OPTIONS, "/api/**").permitAll()
                // Đăng nhập đồng bộ và đăng xuất tự kiểm tra JWT; các API tài khoản còn lại phải đăng nhập (quy tắc /api/** bên dưới)
                .requestMatchers(HttpMethod.POST, "/api/auth/sync-keycloak", "/api/auth/logout").permitAll()
                .requestMatchers("/dang-nhap", "/dang-ky", "/quen-mat-khau", "/dich-vu", "/gioi-thieu", "/lien-he").permitAll()
                .requestMatchers(HttpMethod.GET, "/api/departments", "/api/services/**").permitAll()
                
                // Xóa tài khoản là thao tác không hoàn tác được: bắt buộc JWT của quản trị hệ thống
                .requestMatchers(HttpMethod.POST, "/api/admin/accounts/purge-surplus").hasRole("ADMIN")

                // API quản trị: chặn ngay tại đây người không có vai trò / quyền quản trị; service vẫn kiểm tra quyền từng thao tác
                .requestMatchers("/api/admin/**").access(staff(StaffAccess.ADMIN_PORTAL))

                // Dữ liệu công khai cho khách xem và chọn lịch khám
                .requestMatchers(HttpMethod.GET, "/api/staff-scheduling/departments", "/api/rooms", "/api/staff-scheduling/rooms",
                        "/api/appointments/slots", "/api/appointments/departments", "/api/appointments/last-slot", "/api/appointments/doctors",
                        "/api/medical-examination/services", "/api/medical-examination/service-categories",
                        "/api/queue/public-board").permitAll()

                // Thông tin database và bảng phân quyền chỉ dành cho quản trị; thống kê lịch hẹn chỉ dành cho nhân viên
                .requestMatchers("/api/database/**").access(staff(StaffAccess.MANAGEMENT))
                .requestMatchers(HttpMethod.GET, "/api/appointments/stats").access(staff(StaffAccess.APPOINTMENT))

                // Bệnh nhân xem được dữ liệu của chính mình: controller đối chiếu hồ sơ với người đăng nhập
                .requestMatchers(HttpMethod.GET, "/api/medical-examination/*/patient/*", "/api/medical-examination/vital-signs/history/*",
                        "/api/pharmacy/prescriptions/patient/*", "/api/billing/invoices/patient/*").access(signedIn)

                // Form liên hệ và đặt lịch nhanh: khách gửi không cần đăng nhập, chỉ lễ tân và quản lý xem được
                .requestMatchers(HttpMethod.POST, "/api/public/contact-requests").permitAll()
                .requestMatchers("/api/contact-requests/**").access(staff(StaffAccess.CONTACT_REQUEST))

                // Phân hệ dành cho nhân viên
                .requestMatchers(HttpMethod.GET, "/api/medical-records").access(staff(StaffAccess.EXAMINATION_VIEW))
                // Việc của bác sĩ: điều dưỡng và kỹ thuật viên chỉ ghi sinh hiệu và kết quả cận lâm sàng
                .requestMatchers(HttpMethod.POST, "/api/medical-examination/diagnosis", "/api/medical-examination/lab-orders",
                        "/api/medical-examination/follow-up", "/api/medical-examination/complete").access(staff(StaffAccess.DIAGNOSE))
                .requestMatchers(HttpMethod.GET, "/api/medical-examination/print-summary/*").access(staff(StaffAccess.PRINT_SUMMARY))
                .requestMatchers(HttpMethod.GET, "/api/medical-examination/**").access(staff(StaffAccess.EXAMINATION_VIEW))
                .requestMatchers("/api/medical-examination/**").access(staff(StaffAccess.EXAMINATION))
                .requestMatchers(HttpMethod.GET, "/api/pharmacy/medicines/**", "/api/pharmacy/categories",
                        "/api/pharmacy/prescriptions/**").access(staff(StaffAccess.PRESCRIPTION_VIEW))
                .requestMatchers(HttpMethod.POST, "/api/pharmacy/check-allergies").access(staff(StaffAccess.PRESCRIPTION_VIEW))
                .requestMatchers(HttpMethod.POST, "/api/pharmacy/prescriptions").access(staff(StaffAccess.PRESCRIBE))
                .requestMatchers("/api/pharmacy/**").access(staff(StaffAccess.PHARMACY))
                .requestMatchers("/api/billing/**").access(staff(StaffAccess.BILLING))
                .requestMatchers("/api/reports/**").access(staff(StaffAccess.REPORT))
                .requestMatchers("/api/queue/**").access(staff(StaffAccess.QUEUE))
                .requestMatchers("/api/staff/me").access(signedIn)
                .requestMatchers("/api/attendance/all", "/api/attendance/adjust").access(staff(StaffAccess.MANAGEMENT))
                .requestMatchers(HttpMethod.GET, "/api/staff", "/api/staff/*", "/api/schedules").access(staff(StaffAccess.ANY_STAFF))

                // Mọi API còn lại đều phải đăng nhập; quyền chi tiết do controller và service kiểm tra
                .requestMatchers("/api/**").access(signedIn)

                // Các đường dẫn giao diện
                .anyRequest().permitAll()
            )
            .exceptionHandling(errors -> errors
                .authenticationEntryPoint((request, response, e) -> writeError(response, 401, SESSION_INVALID))
                .accessDeniedHandler((request, response, e) -> writeError(response, 403,
                        "Truy cập bị từ chối: Tài khoản của bạn không có quyền thực hiện chức năng này."))
            )
            .oauth2ResourceServer(oauth2 -> oauth2
                .authenticationEntryPoint((request, response, e) -> writeError(response, 401, SESSION_INVALID))
                .jwt(jwt -> jwt.jwtAuthenticationConverter(jwtAuthConverter))
            );

        return http.build();
    }
}
