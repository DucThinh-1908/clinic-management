package com.clinic.clinic_management;

import com.clinic.clinic_management.service.AllergyMatcher;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Đối chiếu ghi chú dị ứng với thuốc; không cần database. */
class AllergyMatcherTests {

	private static String match(String allergies, String active, String brand) {
		return AllergyMatcher.match(AllergyMatcher.keywords(allergies), active, brand, null);
	}

	@Test
	void plainNegationsMeanNoAllergy() {
		for (String text : List.of("Không", "không có", "Ko", "ko có", "Chưa ghi nhận", "Không có tiền sử dị ứng thuốc",
				"Chưa phát hiện dị ứng", "khong co", "None", "Không rõ", "  ")) {
			assertTrue(AllergyMatcher.keywords(text).isEmpty(), text);
		}
	}

	@Test
	void lettersThatLookLikeNegationDoNotHideAnAllergy() {
		// "ko" nằm trong tên thuốc: trước đây cả ghi chú bị coi là không dị ứng
		assertNotNull(match("Dị ứng Akorn, Penicillin", "Amoxicillin 500mg", "Augmentin"));
		assertNotNull(match("Ibuprofen (ko dùng được)", "Ibuprofen 400mg", "Brufen"));
		// Câu phủ định cho thứ khác không xóa mục dị ứng thuốc
		assertNotNull(match("Penicillin; không có dị ứng thức ăn", "Amoxicillin 500mg", "Augmentin"));
		assertNotNull(match("Không có dị ứng nào ngoài paracetamol", "Paracetamol 500mg", "Panadol Extra"));
	}

	@Test
	void findsTheDrugInsideFreeText() {
		assertNotNull(match("Dị ứng với Ibuprofen", "Ibuprofen 400mg", "Brufen"));
		assertNotNull(match("nổi mề đay khi dùng ibuprofen", "Ibuprofen 400mg", "Brufen"));
		assertNotNull(match("PARACETAMOL", "Paracetamol 500mg + Caffeine 65mg", "Panadol Extra"));
		assertNotNull(match("caffeine", "Paracetamol 500mg + Caffeine 65mg", "Panadol Extra"));
		assertNotNull(match("dị ứng panadol", "Paracetamol 500mg", "Panadol Extra"));
		// Không dấu và gạch nối
		assertNotNull(match("di ung beta-lactam", "Amoxicillin + Clavulanic acid", "Augmentin 625mg"));
	}

	@Test
	void relatedNamesOfTheSameGroupMatch() {
		assertNotNull(match("Penicillin", "Amoxicillin 500mg", "Amoxil"));
		assertNotNull(match("Acetaminophen", "Paracetamol 500mg", "Hapacol"));
		assertNotNull(match("Aspirin", "Ibuprofen 400mg", "Brufen"));
	}

	@Test
	void unrelatedDrugIsNotFlagged() {
		assertNull(match("Penicillin", "Omeprazole 20mg", "Losec"));
		assertNull(match("Dị ứng hải sản, phấn hoa", "Paracetamol 500mg", "Panadol Extra"));
		assertNull(match("Ibuprofen", "Esomeprazole 40mg", "Nexium 40mg"));
	}

	@Test
	void splitsEntriesButKeepsHyphenatedNames() {
		assertEquals(List.of("penicillin", "co trimoxazole", "ibuprofen"),
				AllergyMatcher.keywords("- Penicillin\n- Co-trimoxazole; Thuốc ibuprofen"));
	}
}
