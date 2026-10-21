package com.cycrilabs.vuestra.feed.core.scenario;

import java.text.Normalizer;
import java.util.Locale;

/**
 * Turns generated names into values that are safe for emails and identifiers.
 */
public final class Slugs {
    private Slugs() {
    }

    /**
     * @return the value without accents and anything but ASCII letters and digits, lowercase;
     * e.g. {@code O'Connor-Müller} becomes {@code oconnormuller}
     */
    public static String alphanumeric(final String value) {
        return Normalizer.normalize(value, Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "")
                .replaceAll("[^A-Za-z0-9]", "")
                .toLowerCase(Locale.ROOT);
    }

    /**
     * @return up to {@code length} leading ASCII letters of the value, uppercase, or the fallback
     * if it has none
     */
    public static String letterPrefix(final String value, final int length, final String fallback) {
        final String letters = alphanumeric(value).replaceAll("[0-9]", "");
        if (letters.isEmpty()) {
            return fallback;
        }
        return letters.substring(0, Math.min(length, letters.length())).toUpperCase(Locale.ROOT);
    }
}
