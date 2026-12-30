package com.clinic.clinic_management.service;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Đối chiếu ghi chú dị ứng (văn bản tự do trong hồ sơ bệnh nhân) với một thuốc.
 * Nguyên tắc: thà cảnh báo thừa còn hơn bỏ sót. Ghi chú chỉ được coi là "không dị ứng"
 * khi cả mục đó là một câu phủ định, không phải khi nó tình cờ chứa vài chữ cái giống phủ định.
 */
public final class AllergyMatcher {

    private AllergyMatcher() {}

    private static final Set<String> NEGATIONS = Set.of(
            "khong", "ko", "k", "kg", "khong co", "ko co", "k co", "chua", "chua co", "no", "none", "nil", "na", "n/a",
            "binh thuong", "khong di ung", "ko di ung", "k di ung");

    private static final List<String> NEGATION_PREFIXES = List.of(
            "khong co", "ko co", "khong di ung", "ko di ung", "khong tien su", "khong ghi nhan", "khong phat hien",
            "chua ghi nhan", "chua phat hien", "khong ro");

    // "Không có dị ứng nào ngoài penicillin" vẫn là có dị ứng
    private static final List<String> EXCEPTION_WORDS = List.of("ngoai", "tru ", "nhung", "chi ");

    private static final List<String> LEAD_INS = List.of(
            "tien su di ung voi ", "tien su di ung ", "di ung voi ", "di ung thuoc ", "di ung ", "thuoc ", "nhom ");

    // Từ quá chung, không dùng để so khớp
    private static final Set<String> GENERIC = Set.of("thuoc", "di ung", "tien su", "nhe", "nang");

    // Các tên cùng một hoạt chất / nhóm hay gây dị ứng chéo
    private static final List<List<String>> GROUPS = List.of(
            List.of("paracetamol", "acetaminophen", "panadol", "efferalgan", "hapacol", "tylenol"),
            List.of("penicillin", "penicilin", "amoxicillin", "amoxicilin", "ampicillin", "augmentin", "clavulan", "beta lactam", "betalactam"),
            List.of("nsaid", "aspirin", "ibuprofen", "diclofenac", "naproxen", "meloxicam"));

    /** Chữ thường, bỏ dấu tiếng Việt, gạch nối thành khoảng trắng, gộp khoảng trắng. */
    public static String normalize(String text) {
        if (text == null) {
            return "";
        }
        String s = Normalizer.normalize(text.toLowerCase(), Normalizer.Form.NFD).replaceAll("\\p{M}+", "");
        s = s.replace('đ', 'd').replace('-', ' ');
        return s.replaceAll("\\s+", " ").trim();
    }

    /** Tách ghi chú dị ứng thành các mục cần đối chiếu; danh sách rỗng nghĩa là không ghi nhận dị ứng. */
    public static List<String> keywords(String allergiesText) {
        List<String> result = new ArrayList<>();
        if (allergiesText == null) {
            return result;
        }
        // Ngăn cách bằng dấu phẩy, chấm phẩy, dấu chấm, xuống dòng hoặc gạch đầu dòng (gạch nối trong từ được giữ lại)
        for (String raw : allergiesText.split("[,;.\\n\\r]+|\\s+-\\s+|^\\s*-\\s+")) {
            String token = normalize(raw);
            if (token.isEmpty() || isNegation(token)) {
                continue;
            }
            for (String lead : LEAD_INS) {
                if (token.startsWith(lead)) {
                    token = token.substring(lead.length()).trim();
                    break;
                }
            }
            if (token.length() >= 3 && !GENERIC.contains(token)) {
                result.add(token);
            }
        }
        return result;
    }

    private static boolean isNegation(String token) {
        if (NEGATIONS.contains(token)) {
            return true;
        }
        for (String prefix : NEGATION_PREFIXES) {
            if (token.equals(prefix) || token.startsWith(prefix + " ")) {
                for (String exception : EXCEPTION_WORDS) {
                    if (token.contains(exception)) {
                        return false;
                    }
                }
                return true;
            }
        }
        return false;
    }

    /** Trả về mục dị ứng khớp với thuốc, hoặc null nếu không mục nào khớp. */
    public static String match(List<String> keywords, String activeIngredient, String brandName, String contraindications) {
        String active = normalize(activeIngredient);
        String brand = normalize(brandName);
        String contra = normalize(contraindications);
        List<String> names = drugNames(active, brand);

        for (String kw : keywords) {
            if (active.contains(kw) || brand.contains(kw) || contra.contains(kw)) {
                return kw;
            }
            // Ghi chú dài hơn tên thuốc, ví dụ "noi me day khi dung ibuprofen"
            for (String name : names) {
                if (containsWord(kw, name)) {
                    return kw;
                }
            }
            for (List<String> group : GROUPS) {
                if (containsAny(kw, group) && (containsAny(active, group) || containsAny(brand, group))) {
                    return kw;
                }
            }
        }
        return null;
    }

    /** Tên từng hoạt chất (bỏ hàm lượng) và tên thương mại của thuốc. */
    private static List<String> drugNames(String active, String brand) {
        List<String> names = new ArrayList<>();
        for (String part : active.split("[+,/&()]| va ")) {
            String name = part.replaceAll("\\b\\d+([.,]\\d+)?\\s*(mg|mcg|g|ml|iu|ui|%)?\\b", " ").replaceAll("\\s+", " ").trim();
            if (name.length() >= 4) {
                names.add(name);
            }
        }
        if (!brand.isEmpty()) {
            String firstWord = brand.split(" ")[0];
            if (firstWord.length() >= 5) {
                names.add(firstWord);
            }
        }
        return names;
    }

    private static boolean containsAny(String text, List<String> words) {
        for (String w : words) {
            if (text.contains(w)) {
                return true;
            }
        }
        return false;
    }

    private static boolean containsWord(String text, String word) {
        int from = 0;
        while (true) {
            int i = text.indexOf(word, from);
            if (i < 0) {
                return false;
            }
            int end = i + word.length();
            boolean startOk = i == 0 || !Character.isLetterOrDigit(text.charAt(i - 1));
            boolean endOk = end == text.length() || !Character.isLetterOrDigit(text.charAt(end));
            if (startOk && endOk) {
                return true;
            }
            from = i + 1;
        }
    }
}
