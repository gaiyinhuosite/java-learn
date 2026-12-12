package io.github.gaiyinhuosite.shorten.web.dto;

import io.github.gaiyinhuosite.shorten.ShortenerLimits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.Instant;

public record CreateLinkRequest(
        @NotBlank(message = "url is required")
        @Size(max = ShortenerLimits.MAX_URL_LENGTH)
        @Pattern(
                regexp = ShortenerLimits.URL_PATTERN,
                message = "url must be an absolute http or https URL")
        String url,
        @Pattern(
                regexp = ShortenerLimits.CODE_PATTERN,
                message = "customCode must be 3 to 32 letters or digits")
        String customCode,
        @Min(1) @Max(ShortenerLimits.MAX_TTL_SECONDS) Long ttlSeconds,
        Instant expiresAt) {

    public CreateLinkRequest {
        if (url != null) {
            url = url.strip();
        }
        if (customCode != null) {
            customCode = customCode.strip();
        }
    }
}
