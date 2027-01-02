package com.handymanhub.marketplace.service;

/**
 * How a reviewer is named to everyone else: the first name and the first letter
 * of the last name, "Meena Sharma" as "Meena S.". A one-word name stays as it is.
 * Null when there is no name to show. Never the full name.
 */
public final class ReviewerName {

    private ReviewerName() {}

    public static String of(String fullName) {
        if (fullName == null) {
            return null;
        }
        String[] parts = fullName.trim().split("\\s+");
        if (parts.length == 0 || parts[0].isEmpty()) {
            return null;
        }
        if (parts.length == 1) {
            return parts[0];
        }
        String last = parts[parts.length - 1];
        // A whole character, so a Devanagari or any other letter outside the BMP is not split.
        String initial = new String(Character.toChars(last.codePointAt(0)));
        return parts[0] + " " + initial + ".";
    }
}
