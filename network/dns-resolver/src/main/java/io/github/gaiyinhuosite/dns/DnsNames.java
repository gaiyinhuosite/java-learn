package io.github.gaiyinhuosite.dns;

import java.util.Locale;

public final class DnsNames {

    private DnsNames() {
    }

    public static String normalize(String name) {
        if (name == null || name.isBlank()) {
            throw new DnsException("domain name is required");
        }
        String trimmed = name.trim();
        if (trimmed.equals(".")) {
            return ".";
        }
        if (trimmed.endsWith(".")) {
            trimmed = trimmed.substring(0, trimmed.length() - 1);
        }
        if (trimmed.isEmpty()) {
            return ".";
        }
        String[] labels = trimmed.split("\\.", -1);
        StringBuilder out = new StringBuilder();
        for (String label : labels) {
            if (label.isEmpty()) {
                throw new DnsException("empty label in name: " + name);
            }
            if (label.length() > 63) {
                throw new DnsException("label longer than 63 bytes: " + label);
            }
            if (out.length() > 0) {
                out.append('.');
            }
            out.append(label.toLowerCase(Locale.ROOT));
        }
        if (out.length() > 253) {
            throw new DnsException("name longer than 253 characters: " + name);
        }
        return out.toString();
    }

    public static boolean equal(String left, String right) {
        return normalize(left).equals(normalize(right));
    }
}
