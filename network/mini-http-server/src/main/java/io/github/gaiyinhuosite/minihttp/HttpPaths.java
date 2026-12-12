package io.github.gaiyinhuosite.minihttp;

/**
 * Path helpers shared by the parser, the router, and the static-file handler.
 *
 * <p>A trailing slash is not part of the route key. {@code /users/} and {@code /users} are the same
 * path. The root path stays {@code /}.
 */
final class HttpPaths {

    private HttpPaths() {
    }

    static String stripTrailingSlash(String path) {
        if (path.length() > 1 && path.endsWith("/")) {
            return path.substring(0, path.length() - 1);
        }
        return path;
    }

    static String[] segments(String path) {
        String stripped = stripTrailingSlash(path);
        if (stripped.equals("/")) {
            return new String[0];
        }
        return stripped.substring(1).split("/", -1);
    }
}
