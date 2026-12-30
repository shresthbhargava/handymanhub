package com.handymanhub.shared;

import java.text.Normalizer;

/**
 * Whether a person's name shows as what it is. One rule for onboarding and for
 * the passport, so a name an admin saves always fits on a passport. Rejected:
 * controls (Cc, tab included), format characters (Cf: bidi controls, zero
 * width space, BOM, soft hyphen...) except ZWNJ and ZWJ, which Devanagari
 * spelling needs, unassigned (Cn), private use (Co), surrogates (Cs) and line
 * or paragraph separators (Zl, Zp). Any of those could make the name display
 * as something else. Check the NFC form ({@link #nfc}).
 */
public final class ShowableText {

    /** What onboarding answers (400) for a name that fails; it never quotes the name. */
    public static final String NAME_PROBLEM = "Name has a character that cannot be shown (such as a tab, "
            + "a line break or an invisible character); type it again";

    private static final int ZWNJ = 0x200C;
    private static final int ZWJ = 0x200D;

    private ShowableText() {}

    /** NFC: keyboards differ in how they spell one letter. Null is empty. */
    public static String nfc(String text) {
        return Normalizer.normalize(text == null ? "" : text, Normalizer.Form.NFC);
    }

    /** Whether every character of {@code text} shows as itself. */
    public static boolean isShowable(String text) {
        return text.codePoints().allMatch(ShowableText::isShowable);
    }

    public static boolean isShowable(int codePoint) {
        return switch (Character.getType(codePoint)) {
            case Character.CONTROL, Character.UNASSIGNED, Character.PRIVATE_USE, Character.SURROGATE,
                 Character.LINE_SEPARATOR, Character.PARAGRAPH_SEPARATOR -> false;
            case Character.FORMAT -> codePoint == ZWNJ || codePoint == ZWJ;
            default -> true;
        };
    }
}
