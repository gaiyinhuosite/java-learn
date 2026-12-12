package io.github.gaiyinhuosite.log;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.regex.Pattern;

/**
 * Turns request targets into a stable path, then collapses id-shaped segments so {@code /users/1}
 * and {@code /users/2} share one endpoint.
 */
public final class PathNormalizer {

    private static final Pattern NUMERIC = Pattern.compile("[0-9]+");
    private static final Pattern UUID = Pattern.compile(
            "[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}");

    private PathNormalizer() {}

    /**
     * Absolute path with the query and fragment removed. An {@code http} or {@code https} URL
     * contributes its raw path. Percent-encoding is left as written. Returns {@code ""} when the
     * value is not an absolute path.
     */
    public static String extract(String raw) {
        if (raw == null) {
            return "";
        }
        String value = raw.trim();
        if (value.startsWith("http://") || value.startsWith("https://")) {
            try {
                String path = new URI(value).getRawPath();
                value = path == null ? "" : path;
            } catch (URISyntaxException failure) {
                return "";
            }
        }
        int hash = value.indexOf('#');
        if (hash >= 0) {
            value = value.substring(0, hash);
        }
        int query = value.indexOf('?');
        if (query >= 0) {
            value = value.substring(0, query);
        }
        if (value.isEmpty() || value.charAt(0) != '/') {
            return "";
        }
        return value;
    }

    /**
     * Replaces an all-digit segment or a UUID segment with {@code {id}}. Other segments, including
     * {@code v1} and {@code 12a}, stay as they are.
     */
    public static String normalize(String path) {
        if (path == null || path.isEmpty()) {
            return "";
        }
        StringBuilder out = new StringBuilder(path.length());
        int start = 0;
        for (int i = 0; i <= path.length(); i++) {
            if (i == path.length() || path.charAt(i) == '/') {
                if (i > start) {
                    String segment = path.substring(start, i);
                    out.append(isId(segment) ? "{id}" : segment);
                }
                if (i < path.length()) {
                    out.append('/');
                }
                start = i + 1;
            }
        }
        return out.toString();
    }

    private static boolean isId(String segment) {
        return NUMERIC.matcher(segment).matches() || UUID.matcher(segment).matches();
    }
}
