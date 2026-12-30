package com.handymanhub.passport.service;

import java.text.Normalizer;

/**
 * The name on a passport: the account's name as the admin onboarded it, never
 * free text. The worker chooses it in full or the first name only. NFC, words
 * separated by any space separator (Unicode Zs) and joined by one space, at
 * most 30 characters (code points). Rejected: controls (Cc), format characters
 * (Cf: bidi controls, zero width space, BOM, soft hyphen...) except ZWNJ and
 * ZWJ, which Devanagari spelling needs, unassigned (Cn), private use (Co),
 * surrogates (Cs) and line or paragraph separators. Any of those could make
 * the name display as something else.
 */
public final class PassportName {

    public enum Form { FULL, FIRST }

    public static final int MAX_LENGTH = 30;

    private static final int ZWNJ = 0x200C;
    private static final int ZWJ = 0x200D;

    private PassportName() {}

    /** @throws IllegalArgumentException (400) when the name can't go on a passport. */
    public static String of(String accountName, Form form) {
        if (form == null) {
            throw new IllegalArgumentException("Choose the full name or the first name");
        }
        String name = Normalizer.normalize(accountName == null ? "" : accountName, Normalizer.Form.NFC);
        name.codePoints().forEach(c -> {
            if (!showable(c)) {
                throw new IllegalArgumentException("The account name has a character a passport can't show; "
                        + "an admin must correct it");
            }
        });
        String trimmed = name.replaceAll("^\\p{Zs}+|\\p{Zs}+$", "");
        if (trimmed.isEmpty()) {
            throw new IllegalArgumentException("The account has no name");
        }
        String[] words = trimmed.split("\\p{Zs}+");
        String shown = form == Form.FIRST ? words[0] : String.join(" ", words);
        if (shown.codePointCount(0, shown.length()) > MAX_LENGTH) {
            throw new IllegalArgumentException("A passport name has at most " + MAX_LENGTH
                    + " characters; choose the first name only");
        }
        return shown;
    }

    private static boolean showable(int c) {
        return switch (Character.getType(c)) {
            case Character.CONTROL, Character.UNASSIGNED, Character.PRIVATE_USE, Character.SURROGATE,
                 Character.LINE_SEPARATOR, Character.PARAGRAPH_SEPARATOR -> false;
            case Character.FORMAT -> c == ZWNJ || c == ZWJ;
            default -> true;
        };
    }
}
