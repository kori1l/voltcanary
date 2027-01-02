package com.voltcanary.aiagent.service;

import java.util.regex.Pattern;

/** Names in quotation marks of any supported language. */
final class QuotedText {

    private static final String OPENING = "«\"“„「";
    private static final String CLOSING = "»\"”“」";
    private static final Pattern MARKS = Pattern.compile("^[" + OPENING + "']|[" + CLOSING + "']$");

    private QuotedText() {}

    /** Whether the text contains exactly this value between a pair of marks. */
    static boolean contains(String text, String value) {
        for (int pair = 0; pair < OPENING.length(); pair++) {
            if (text.contains(OPENING.charAt(pair) + value + CLOSING.charAt(pair))) {
                return true;
            }
        }
        return false;
    }

    static String unquote(String value) {
        return MARKS.matcher(value.strip()).replaceAll("").strip();
    }
}
