package io.github.gaiyinhuosite.shorten.web.dto;

import java.time.Instant;

public record LinkResponse(String code, String url, String shortUrl, Instant createdAt, Instant expiresAt) {
}
