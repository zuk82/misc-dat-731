package com.example.asu.observe;

/** Discards overflow immediately. Never leaves half a supplementary character. */
public final class BoundedContent {
    public static final int LIMIT = 160;
    public final String text;
    public final String description;
    public final boolean complete;

    public BoundedContent(String text, String description, boolean readable) {
        this.complete = readable && text.length() <= LIMIT && description.length() <= LIMIT;
        this.text = clip(text);
        this.description = clip(description);
    }

    private static String clip(String value) {
        if (value.length() <= LIMIT) return value;
        int end = Character.isHighSurrogate(value.charAt(LIMIT - 1)) ? LIMIT - 1 : LIMIT;
        return value.substring(0, end);
    }
}
