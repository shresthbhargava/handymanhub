package com.handymanhub.passport;

import com.handymanhub.passport.service.PassportName;
import com.handymanhub.passport.service.PassportName.Form;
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
        assertEquals("Ram Kumar Yadav", PassportName.of("  Ram   Kumar\tYadav ", Form.FULL));
        assertEquals("Ram", PassportName.of("  Ram   Kumar\tYadav ", Form.FIRST));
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
                "Ram\u0007", "Ram\u0000", "Ram\u2028Kumar", "Ram\u200eKumar")) {
            assertThrows(IllegalArgumentException.class, () -> PassportName.of(bad, Form.FULL),
                    () -> bad.codePoints().mapToObj(Integer::toHexString).toList().toString());
        }
    }

    // Devanagari spelling needs the zero-width joiners.
    @Test
    void zeroWidthJoinersStay() {
        assertEquals("क्\u200dष", PassportName.of("क्\u200dष", Form.FULL));
        assertEquals("र्\u200cक", PassportName.of("र्\u200cक", Form.FULL));
    }

    @Test
    void anEmptyNameIsRejected() {
        for (String bad : new String[] {"", "   ", null}) {
            assertThrows(IllegalArgumentException.class, () -> PassportName.of(bad, Form.FULL));
        }
        assertThrows(IllegalArgumentException.class, () -> PassportName.of("Ram", null));
    }
}
