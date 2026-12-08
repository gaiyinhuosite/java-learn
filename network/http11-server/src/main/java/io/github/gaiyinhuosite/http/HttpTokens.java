package io.github.gaiyinhuosite.http;

/** RFC 9110 token characters. Header names and methods are tokens. */
final class HttpTokens {

    private HttpTokens() {}

    static boolean isToken(String value) {
        if (value == null || value.isEmpty()) {
            return false;
        }
        for (int i = 0; i < value.length(); i++) {
            if (!isTchar(value.charAt(i))) {
                return false;
            }
        }
        return true;
    }

    static boolean isTchar(char c) {
        return (c >= '0' && c <= '9')
                || (c >= 'A' && c <= 'Z')
                || (c >= 'a' && c <= 'z')
                || c == '!'
                || c == '#'
                || c == '$'
                || c == '%'
                || c == '&'
                || c == '\''
                || c == '*'
                || c == '+'
                || c == '-'
                || c == '.'
                || c == '^'
                || c == '_'
                || c == '`'
                || c == '|'
                || c == '~';
    }
}
