package com.handymanhub.passport.service;

import java.text.Normalizer;
import java.util.Set;

/**
 * The name on a passport: the account's name as the admin onboarded it, never
 * free text. The worker chooses it in full or the first name only. NFC, at
 * most 30 characters (code points), and no control or bidi characters, which
 * could make it display as something else.
 */
public final class PassportName {

    public enum Form { FULL, FIRST }

    public static final int MAX_LENGTH = 30;

    // Bidi embeddings, overrides, isolates and marks. ZWJ and ZWNJ stay:
    // Devanagari spelling uses them.
    private static final Set<Integer> BIDI = Set.of(0x061C, 0x200E, 0x200F, 0x202A, 0x202B, 0x202C, 0x202D,
            0x202E, 0x2066, 0x2067, 0x2068, 0x2069);

    private PassportName() {}

    /** @throws IllegalArgumentException (400) when the name can't go on a passport. */
    public static String of(String accountName, Form form) {
        if (form == null) {
            throw new IllegalArgumentException("Choose the full name or the first name");
        }
        String name = Normalizer.normalize(accountName == null ? "" : accountName, Normalizer.Form.NFC);
        name.codePoints().forEach(c -> {
            int type = Character.getType(c);
            if (BIDI.contains(c) || type == Character.CONTROL && !isWhitespace(c)
                    || type == Character.LINE_SEPARATOR || type == Character.PARAGRAPH_SEPARATOR) {
                throw new IllegalArgumentException("The account name has a character a passport can't show; "
                        + "an admin must correct it");
            }
        });
        String[] words = name.strip().split("[ \\t]+");
        String shown = form == Form.FIRST ? words[0] : String.join(" ", words);
        if (shown.isEmpty()) {
            throw new IllegalArgumentException("The account has no name");
        }
        if (shown.codePointCount(0, shown.length()) > MAX_LENGTH) {
            throw new IllegalArgumentException("A passport name has at most " + MAX_LENGTH
                    + " characters; choose the first name only");
        }
        return shown;
    }

    // Tabs between words are spacing, not content.
    private static boolean isWhitespace(int c) {
        return c == '\t';
    }
}
