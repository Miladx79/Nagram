package org.telegram.ui.Cells;

/**
 * "Show full file names" (ported from Nagram X Turbo 6199999e): long names without spaces get
 * zero-width break opportunities so the bubble can wrap them across lines instead of cutting
 * them with a middle ellipsis. Pure logic, no Android dependencies.
 */
public final class DocumentNameWrap {

    /** A break opportunity is inserted after this many code points without whitespace. */
    public static final int SEGMENT = 16;

    private DocumentNameWrap() {
    }

    public static String insertBreakOpportunities(String name) {
        if (name == null) {
            return null;
        }
        StringBuilder builder = null;
        int segmentLength = 0;
        int lastBreak = 0;
        for (int i = 0; i < name.length(); ) {
            int codePoint = name.codePointAt(i);
            int width = Character.charCount(codePoint);
            if (Character.isWhitespace(codePoint)) {
                segmentLength = 0;
            } else {
                segmentLength++;
                if (segmentLength >= SEGMENT) {
                    int next = i + width;
                    if (next < name.length()) {
                        int nextCodePoint = name.codePointAt(next);
                        if (canBreakBetween(codePoint, nextCodePoint)) {
                            if (builder == null) {
                                builder = new StringBuilder(name.length() + name.length() / SEGMENT + 1);
                            }
                            builder.append(name, lastBreak, next).append('\u200B');
                            lastBreak = next;
                            segmentLength = 0;
                        }
                    }
                }
            }
            i += width;
        }
        if (builder == null) {
            return name;
        }
        builder.append(name, lastBreak, name.length());
        return builder.toString();
    }

    /** Never split a combining mark, a ZWJ sequence, a flag pair or a skin tone from what it modifies. */
    static boolean canBreakBetween(int codePoint, int nextCodePoint) {
        int type = Character.getType(nextCodePoint);
        if (type == Character.NON_SPACING_MARK || type == Character.COMBINING_SPACING_MARK || type == Character.ENCLOSING_MARK) {
            return false;
        }
        if (codePoint == 0x200D || nextCodePoint == 0x200D) {
            return false;
        }
        if (nextCodePoint >= 0x1F1E6 && nextCodePoint <= 0x1F1FF) {
            return false;
        }
        if (nextCodePoint >= 0x1F3FB && nextCodePoint <= 0x1F3FF) {
            return false;
        }
        if (nextCodePoint >= 0xFE00 && nextCodePoint <= 0xFE0F) {
            return false;
        }
        return true;
    }
}
