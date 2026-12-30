package com.handymanhub.passport.service;

import com.handymanhub.shared.ShowableText;

/**
 * The name on a passport: the account's name as the admin onboarded it, never
 * free text. The worker chooses it in full or the first name only. NFC, words
 * separated by any space separator (Unicode Zs) and joined by one space, at
 * most 30 characters (code points). Characters that could make the name
 * display as something else are rejected by {@link ShowableText}, the rule
 * onboarding also applies, so only a name saved before that rule can fail it.
 */
public final class PassportName {

    public enum Form { FULL, FIRST }

    public static final int MAX_LENGTH = 30;

    private PassportName() {}

    /** @throws IllegalArgumentException (400) when the name can't go on a passport. */
    public static String of(String accountName, Form form) {
        if (form == null) {
            throw new IllegalArgumentException("Choose the full name or the first name");
        }
        String name = ShowableText.nfc(accountName);
        if (!ShowableText.isShowable(name)) {
            throw new IllegalArgumentException("The account name has a character a passport can't show; "
                    + "an admin must correct it");
        }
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
}
