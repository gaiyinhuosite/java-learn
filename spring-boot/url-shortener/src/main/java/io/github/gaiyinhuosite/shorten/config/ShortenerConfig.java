package io.github.gaiyinhuosite.shorten.config;

import io.github.gaiyinhuosite.shorten.hash.IpHasher;
import io.github.gaiyinhuosite.shorten.id.SnowflakeIdGenerator;
import io.github.gaiyinhuosite.shorten.ratelimit.SlidingWindowRateLimiter;
import io.github.gaiyinhuosite.shorten.time.MutableClock;
import java.time.Clock;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class ShortenerConfig {

    @Bean
    Clock clock(ShortenerProperties properties) {
        String mode = properties.getClock();
        if ("system".equals(mode)) {
            return Clock.systemUTC();
        }
        if ("mutable".equals(mode)) {
            return new MutableClock(MutableClock.DEFAULT_START);
        }
        throw new IllegalArgumentException("shortener.clock must be system or mutable");
    }

    @Bean
    SnowflakeIdGenerator snowflakeIdGenerator(ShortenerProperties properties, Clock clock) {
        return new SnowflakeIdGenerator(
                properties.getSnowflakeWorkerId(), clock, SnowflakeIdGenerator.systemSleeper());
    }

    @Bean
    SlidingWindowRateLimiter slidingWindowRateLimiter(ShortenerProperties properties, Clock clock) {
        ShortenerProperties.RateLimit limit = properties.getRateLimit();
        return new SlidingWindowRateLimiter(limit.getMaxRequests(), limit.getWindow(), clock);
    }

    @Bean
    IpHasher ipHasher(ShortenerProperties properties) {
        return new IpHasher(properties.getIpHashSalt());
    }
}
