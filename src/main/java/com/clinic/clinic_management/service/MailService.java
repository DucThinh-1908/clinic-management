package com.clinic.clinic_management.service;

import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeMessage;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.util.Properties;
import java.util.regex.Pattern;

/**
 * Gửi email từ ứng dụng qua máy chủ SMTP cấu hình bằng app.mail.*.
 * Chưa cấu hình thì {@link #isConfigured()} trả về false và nơi gọi phải ghi nhận là chưa gửi,
 * không được báo thành công.
 */
@Service
public class MailService {

    private static final Pattern EMAIL = Pattern.compile("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$");

    private final boolean enabled;
    private final String host;
    private final int port;
    private final String username;
    private final String password;
    private final String from;
    private final String fromName;
    private final String encryption;

    public MailService(
            @Value("${app.mail.enabled:true}") boolean enabled,
            @Value("${app.mail.host:}") String host,
            @Value("${app.mail.port:587}") int port,
            @Value("${app.mail.username:}") String username,
            @Value("${app.mail.password:}") String password,
            @Value("${app.mail.from:}") String from,
            @Value("${app.mail.from-name:CarePlus Clinic}") String fromName,
            @Value("${app.mail.encryption:starttls}") String encryption
    ) {
        this.enabled = enabled;
        this.host = host == null ? "" : host.trim();
        this.port = port;
        this.username = username == null ? "" : username.trim();
        // Mật khẩu ứng dụng Gmail hiển thị dạng "xxxx xxxx xxxx xxxx": bỏ khoảng trắng khi dán nguyên như vậy
        this.password = password == null ? "" : password.replace(" ", "");
        String sender = from == null ? "" : from.trim();
        this.from = sender.isEmpty() ? this.username : sender;
        this.fromName = fromName;
        this.encryption = encryption == null ? "" : encryption.trim().toLowerCase();
    }

    public boolean isConfigured() {
        return enabled && !host.isEmpty() && isValidEmail(from);
    }

    public static boolean isValidEmail(String email) {
        return email != null && email.length() <= 150 && EMAIL.matcher(email.trim()).matches();
    }

    /**
     * Gửi một thư HTML. Ném lỗi khi chưa cấu hình, địa chỉ sai hoặc máy chủ thư từ chối.
     */
    public void send(String to, String subject, String htmlBody) {
        if (!isConfigured()) {
            throw new IllegalStateException("Hệ thống chưa được cấu hình máy chủ gửi email");
        }
        if (!isValidEmail(to)) {
            throw new IllegalArgumentException("Địa chỉ email người nhận không hợp lệ");
        }
        try {
            JavaMailSenderImpl sender = new JavaMailSenderImpl();
            sender.setHost(host);
            sender.setPort(port);
            sender.setDefaultEncoding(StandardCharsets.UTF_8.name());
            Properties props = sender.getJavaMailProperties();
            props.put("mail.smtp.connectiontimeout", "10000");
            props.put("mail.smtp.timeout", "15000");
            props.put("mail.smtp.writetimeout", "15000");
            if (!username.isEmpty()) {
                sender.setUsername(username);
                sender.setPassword(password);
                props.put("mail.smtp.auth", "true");
            }
            if ("ssl".equals(encryption)) {
                props.put("mail.smtp.ssl.enable", "true");
            } else if ("starttls".equals(encryption)) {
                props.put("mail.smtp.starttls.enable", "true");
                props.put("mail.smtp.starttls.required", "true");
            }

            MimeMessage message = sender.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(message, false, StandardCharsets.UTF_8.name());
            helper.setFrom(new InternetAddress(from, fromName, StandardCharsets.UTF_8.name()));
            helper.setTo(to.trim());
            helper.setSubject(subject);
            helper.setText(htmlBody, true);
            sender.send(message);
        } catch (IllegalArgumentException | IllegalStateException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalStateException("Không gửi được email: " + rootMessage(e), e);
        }
    }

    /** Khung thư chung của phòng khám; nội dung truyền vào phải là HTML đã được escape. */
    public static String layout(String title, String bodyHtml) {
        return "<div style=\"font-family:Arial,Helvetica,sans-serif;font-size:14px;color:#1f2937;max-width:640px;margin:0 auto\">"
                + "<div style=\"background:#0f766e;color:#ffffff;padding:16px 20px;border-radius:8px 8px 0 0\">"
                + "<strong style=\"font-size:16px\">CarePlus Clinic</strong></div>"
                + "<div style=\"border:1px solid #e5e7eb;border-top:none;padding:20px;border-radius:0 0 8px 8px\">"
                + "<h2 style=\"font-size:17px;margin:0 0 14px\">" + escape(title) + "</h2>"
                + bodyHtml
                + "<p style=\"color:#6b7280;font-size:12px;margin:22px 0 0\">Thư này được gửi tự động, vui lòng không trả lời.</p>"
                + "</div></div>";
    }

    public static String escape(String text) {
        if (text == null) {
            return "";
        }
        return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;");
    }

    private static String rootMessage(Throwable e) {
        Throwable t = e;
        while (t.getCause() != null && t.getCause() != t) {
            t = t.getCause();
        }
        String msg = t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage();
        msg = msg.replaceAll("\\s+", " ").trim();
        return msg.length() > 180 ? msg.substring(0, 180) : msg;
    }
}
