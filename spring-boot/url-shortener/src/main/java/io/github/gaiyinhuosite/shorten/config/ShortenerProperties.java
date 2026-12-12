package io.github.gaiyinhuosite.shorten.config;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

@Validated
@ConfigurationProperties(prefix = "shortener")
public class ShortenerProperties {

    @NotBlank
    private String publicBaseUrl = "http://localhost:8080";

    @NotBlank
    private String ipHashSalt = "dev-salt-change-me";

    @Min(0)
    @Max(1023)
    private int snowflakeWorkerId = 1;

    @Min(1)
    @Max(50)
    private int topReferrers = 5;

    @Min(1)
    @Max(100)
    private int recentClicks = 20;

    private String clock = "system";

    @Valid
    private RateLimit rateLimit = new RateLimit();

    public String getPublicBaseUrl() {
        return publicBaseUrl;
    }

    public void setPublicBaseUrl(String publicBaseUrl) {
        this.publicBaseUrl = publicBaseUrl;
    }

    public String getIpHashSalt() {
        return ipHashSalt;
    }

    public void setIpHashSalt(String ipHashSalt) {
        this.ipHashSalt = ipHashSalt;
    }

    public int getSnowflakeWorkerId() {
        return snowflakeWorkerId;
    }

    public void setSnowflakeWorkerId(int snowflakeWorkerId) {
        this.snowflakeWorkerId = snowflakeWorkerId;
    }

    public int getTopReferrers() {
        return topReferrers;
    }

    public void setTopReferrers(int topReferrers) {
        this.topReferrers = topReferrers;
    }

    public int getRecentClicks() {
        return recentClicks;
    }

    public void setRecentClicks(int recentClicks) {
        this.recentClicks = recentClicks;
    }

    public String getClock() {
        return clock;
    }

    public void setClock(String clock) {
        this.clock = clock;
    }

    public RateLimit getRateLimit() {
        return rateLimit;
    }

    public void setRateLimit(RateLimit rateLimit) {
        this.rateLimit = rateLimit;
    }

    public static class RateLimit {

        @Min(1)
        @Max(1_000_000)
        private int maxRequests = 30;

        @NotNull
        private Duration window = Duration.ofSeconds(60);

        public int getMaxRequests() {
            return maxRequests;
        }

        public void setMaxRequests(int maxRequests) {
            this.maxRequests = maxRequests;
        }

        public Duration getWindow() {
            return window;
        }

        public void setWindow(Duration window) {
            if (window != null && (window.isNegative() || window.isZero() || window.toMillis() < 1L)) {
                throw new IllegalArgumentException("shortener.rate-limit.window must be at least 1ms");
            }
            this.window = window;
        }
    }
}
