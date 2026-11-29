package com.koshly.user;

import java.text.Normalizer;

/** Rules for a person's full name: the same as the app (validateFullName) and Firestore's rules. */
public final class FullNames {

    /**
     * Letters in any language (José, Zoë, Nguyễn), spaces, apostrophes, periods and hyphens;
     * starts with a letter. Allows a leading/trailing space here because it's trimmed after.
     */
    public static final String PATTERN = "^\\s*\\p{L}[\\p{L}\\p{M} .'’-]*\\s*$";

    private FullNames() {
    }

    /** Trims, joins runs of spaces and uses the composed form of accented letters. */
    public static String normalize(String raw) {
        return Normalizer.normalize(raw, Normalizer.Form.NFC).trim().replaceAll("\\s+", " ");
    }
}
