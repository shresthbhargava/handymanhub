package com.handymanhub.passport;

import com.handymanhub.passport.service.PassportName;
import com.handymanhub.passport.service.PassportName.Form;
import com.handymanhub.shared.ShowableText;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

// The name on a passport is the account's name, as the admin onboarded it:
// in full or the first name only, NFC, at most 30 characters, and nothing that
// could make it display as something else.
class PassportNameTest {

    @Test
    void fullOrFirstName() {
        assertEquals("सुनीता देवी", PassportName.of("सुनीता देवी", Form.FULL));
        assertEquals("सुनीता", PassportName.of("सुनीता देवी", Form.FIRST));
        assertEquals("Ram Kumar Yadav", PassportName.of(" \u00a0Ram   Kumar Yadav\u00a0", Form.FULL));
        assertEquals("Ram", PassportName.of(" \u00a0Ram   Kumar Yadav\u00a0", Form.FIRST));
    }

    // Any space separator (Unicode Zs) separates words, and becomes one space.
    @Test
    void noBreakAndOtherSpacesSeparateWords() {
        assertEquals("Ram Kumar", PassportName.of("Ram\u00a0Kumar", Form.FULL));
        assertEquals("Ram Kumar", PassportName.of("Ram\u2003\u202fKumar", Form.FULL));
        assertEquals("Ram", PassportName.of("Ram\u00a0Kumar", Form.FIRST));
    }

    @Test
    void normalisedToNfc() {
        // e + combining acute, and क + nukta: NFC composes the first; क़ (U+0958)
        // is a composition exclusion, so NFC gives क + nukta.
        assertEquals("Andr\u00e9", PassportName.of("Andre\u0301", Form.FULL));
        assertEquals("\u0915\u093c", PassportName.of("\u0958", Form.FULL));
    }

    @Test
    void atMostThirtyCharacters() {
        assertEquals("क".repeat(30), PassportName.of("क".repeat(30), Form.FULL));
        IllegalArgumentException tooLong = assertThrows(IllegalArgumentException.class,
                () -> PassportName.of("क".repeat(31), Form.FULL));
        assertTrue(tooLong.getMessage().contains("30"), tooLong.getMessage());
        // A long full name can still go on as the first name.
        assertEquals("Ram", PassportName.of("Ram " + "x".repeat(40), Form.FIRST));
    }

    @Test
    void bidiAndControlCharactersAreRejected() {
        for (String bad : List.of("Ram\u202eKumar", "Ram\u200fKumar", "Ram\u2066Kumar\u2069", "Ram\u061c",
                "Ram\u0007", "Ram\u0000", "Ram\u2028Kumar", "Ram\u200eKumar", "Ram\tKumar",
                // Zero width space and BOM (Cf), soft hyphen (Cf), private use (Co),
                // unassigned (Cn), a lone surrogate (Cs).
                "Ram\u200bKumar", "\ufeffRam", "Ram\u00adKumar", "Ram\ue000", "Ram\udb80\udc00", "Ram\u0378",
                "Ram\ud800")) {
            assertThrows(IllegalArgumentException.class, () -> PassportName.of(bad, Form.FULL),
                    () -> bad.codePoints().mapToObj(Integer::toHexString).toList().toString());
        }
    }

    // Devanagari spelling needs the zero-width joiners.
    @Test
    void zeroWidthJoinersStay() {
        assertEquals("क्\u200dष", PassportName.of("क्\u200dष", Form.FULL));
        assertEquals("र्\u200cक", PassportName.of("र्\u200cक", Form.FULL));
        // A whole name with both, in full and first only.
        String name = "लक्\u200dष्मी शर्\u200cमा";
        assertEquals(name, PassportName.of(name, Form.FULL));
        assertEquals("लक्\u200dष्मी", PassportName.of(name, Form.FIRST));
    }

    @Test
    void anEmptyNameIsRejected() {
        for (String bad : new String[] {"", "   ", null}) {
            assertThrows(IllegalArgumentException.class, () -> PassportName.of(bad, Form.FULL));
        }
        assertThrows(IllegalArgumentException.class, () -> PassportName.of("Ram", null));
    }

    // One rule with onboarding (ShowableText), so the two cannot drift: every
    // character of the BMP and a stretch beyond it goes on a passport exactly
    // when onboarding accepts it.
    @Test
    void theSameCharactersAsOnboardingAccepts() {
        for (int c = 0; c <= 0x2FFFF; c++) {
            if (Character.getType(c) == Character.SPACE_SEPARATOR) {
                continue;
            }
            String name = "A" + new String(Character.toChars(c));
            if (!java.text.Normalizer.isNormalized(name, java.text.Normalizer.Form.NFC)) {
                continue;
            }
            boolean onPassport;
            try {
                PassportName.of(name, Form.FULL);
                onPassport = true;
            } catch (IllegalArgumentException e) {
                onPassport = !e.getMessage().contains("can't show");
            }
            assertEquals(ShowableText.isShowable(name), onPassport, Integer.toHexString(c));
        }
    }
}
