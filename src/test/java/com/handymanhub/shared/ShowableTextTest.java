package com.handymanhub.shared;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

// The one rule for a person's name: onboarding and the passport both use it,
// so a name an admin could save always fits on a passport.
class ShowableTextTest {

    @Test
    void lettersMarksSpacesAndTheJoinersDevanagariNeedsAreShowable() {
        for (String name : new String[] {"Sunita Devi", "सुनीता देवी", "क्\u200Dष", "क्\u200Cष", "José", "O'Brien-Smith",
                "Ravi\u00A0Kumar"}) {
            assertTrue(ShowableText.isShowable(name), name);
        }
    }

    @Test
    void controlsFormatCharactersUnassignedPrivateUseSurrogatesAndSeparatorsAreNot() {
        for (String bad : new String[] {
                "Ravi\tKumar",           // Cc, tab included
                "Ravi\nKumar",           // Cc
                "Ravi\u200BKumar",       // Cf: zero width space
                "Ravi\u202EKumar",       // Cf: right-to-left override
                "\uFEFFRavi",            // Cf: BOM
                "Ra\u00ADvi",            // Cf: soft hyphen
                "Ravi\u0378",            // Cn: unassigned
                "Ravi\uE000",            // Co: private use
                "Ravi\uD800",            // Cs: a lone surrogate
                "Ravi\u2028Kumar",       // Zl
                "Ravi\u2029Kumar"}) {    // Zp
            assertFalse(ShowableText.isShowable(bad), bad.codePoints().mapToObj(Integer::toHexString).toList()
                    .toString());
        }
    }

    @Test
    void nfcComposesWhatKeyboardsSpellApart() {
        assertEquals("José", ShowableText.nfc("Jose\u0301"));
        assertEquals("", ShowableText.nfc(null));
    }
}
