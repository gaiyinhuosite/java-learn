package io.github.gaiyinhuosite.shorten.service;

final class TextClip {

    private TextClip() {
    }

    static String clip(String value, int max) {
        if (value == null) {
            return null;
        }
        String trimmed = value.strip();
        if (trimmed.isEmpty()) {
            return null;
        }
        if (trimmed.length() <= max) {
            return trimmed;
        }
        return trimmed.substring(0, max);
    }
}
