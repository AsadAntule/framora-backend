package com.framora.util;

import java.util.regex.Pattern;

/**
 * Server side input clean-up (SRS 5.3): removes HTML tags and control characters from free text so
 * that stored comments and messages can never carry script markup. Plain text such as "a &lt; b" is kept.
 * The frontend must still render these values as text, never as HTML.
 */
public final class TextSanitizer {

    private static final Pattern HTML_TAG = Pattern.compile("</?[a-zA-Z!][^>]*>");
    private static final Pattern CONTROL_CHARS = Pattern.compile("[\\p{Cntrl}&&[^\\r\\n\\t]]");

    private TextSanitizer() {}

    /** Returns the cleaned and trimmed text, or null when the input is null. */
    public static String clean(String input) {
        if (input == null) {
            return null;
        }
        String text = HTML_TAG.matcher(input).replaceAll("");
        text = CONTROL_CHARS.matcher(text).replaceAll("");
        return text.strip();
    }

    /** Like {@link #clean(String)} but returns an empty string instead of null. */
    public static String cleanOrEmpty(String input) {
        String cleaned = clean(input);
        return cleaned == null ? "" : cleaned;
    }
}
