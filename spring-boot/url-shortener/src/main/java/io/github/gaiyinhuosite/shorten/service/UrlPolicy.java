package io.github.gaiyinhuosite.shorten.service;

import io.github.gaiyinhuosite.shorten.ShortenerLimits;
import io.github.gaiyinhuosite.shorten.error.ApiException;
import java.net.URI;
import java.net.URISyntaxException;

final class UrlPolicy {

    private UrlPolicy() {
    }

    static String canonicalize(String raw) {
        if (raw == null || raw.isBlank()) {
            throw invalid();
        }
        String trimmed = raw.strip();
        if (trimmed.indexOf('\\') >= 0 || trimmed.length() > ShortenerLimits.MAX_URL_LENGTH) {
            throw invalid();
        }
        URI uri;
        try {
            uri = new URI(trimmed);
        } catch (URISyntaxException ex) {
            throw invalid();
        }
        String scheme = uri.getScheme();
        if (scheme == null || !(scheme.equalsIgnoreCase("http") || scheme.equalsIgnoreCase("https"))) {
            throw invalid();
        }
        if (uri.getHost() == null || uri.getHost().isBlank()) {
            throw invalid();
        }
        return trimmed;
    }

    private static ApiException invalid() {
        return ApiException.validation("url must be an absolute http or https URL");
    }
}
