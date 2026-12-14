package com.clinic.clinic_management.service;

import java.util.regex.Pattern;

/**
 * Kiểm tra email của tài khoản đăng nhập. Tài khoản Google được ghép theo email nên email sai sẽ không đăng nhập được.
 * Quy tắc phải khớp với frontend/src/utils/email.ts.
 */
final class AccountEmailValidator {

    private static final int MAX_LENGTH = 100;
    private static final Pattern EMAIL = Pattern.compile("^[a-z0-9_%+-]+(\\.[a-z0-9_%+-]+)*@([a-z0-9-]+\\.)+[a-z]{2,}$");

    private AccountEmailValidator() {}

    /** Trả về email đã chuẩn hóa (bỏ khoảng trắng, chữ thường) hoặc báo lỗi. */
    static String normalize(String rawEmail) {
        String email = rawEmail == null ? "" : rawEmail.trim().toLowerCase(java.util.Locale.ROOT);
        if (email.isEmpty()) {
            throw new IllegalArgumentException("Vui lòng nhập email cho tài khoản.");
        }
        if (email.length() > MAX_LENGTH || !EMAIL.matcher(email).matches()) {
            throw new IllegalArgumentException("Email không đúng định dạng. Ví dụ đúng: nguyenvana@gmail.com.");
        }
        String domain = email.substring(email.indexOf('@') + 1);
        if (isGmailTypo(domain)) {
            throw new IllegalArgumentException("Tên miền '" + domain + "' không đúng. Có phải bạn muốn nhập @gmail.com?");
        }
        if ("gmail.com".equals(domain)) {
            String name = email.substring(0, email.indexOf('@'));
            int length = name.replace(".", "").length();
            if (!name.matches("[a-z0-9.]+") || length < 6 || length > 30) {
                throw new IllegalArgumentException("Địa chỉ Gmail không hợp lệ: phần trước @gmail.com phải có 6–30 ký tự, chỉ gồm chữ cái không dấu, chữ số và dấu chấm.");
            }
        }
        return email;
    }

    /** Tên miền gần giống gmail.com (gmaiil.com, gmial.com, gmail.con...). Các dịch vụ thật như ymail.com, mail.com không bị tính. */
    private static boolean isGmailTypo(String domain) {
        if ("gmail.com".equals(domain)) return false;
        return domain.startsWith("gmail.") || (domain.startsWith("g") && editDistance(domain, "gmail.com") <= 2);
    }

    private static int editDistance(String a, String b) {
        int[] previous = new int[b.length() + 1];
        for (int j = 0; j <= b.length(); j++) previous[j] = j;
        for (int i = 1; i <= a.length(); i++) {
            int[] current = new int[b.length() + 1];
            current[0] = i;
            for (int j = 1; j <= b.length(); j++) {
                int replace = previous[j - 1] + (a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1);
                current[j] = Math.min(replace, Math.min(previous[j], current[j - 1]) + 1);
            }
            previous = current;
        }
        return previous[b.length()];
    }
}
