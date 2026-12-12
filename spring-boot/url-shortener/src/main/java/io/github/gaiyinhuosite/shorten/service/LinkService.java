package io.github.gaiyinhuosite.shorten.service;

import io.github.gaiyinhuosite.shorten.ShortenerLimits;
import io.github.gaiyinhuosite.shorten.config.ShortenerProperties;
import io.github.gaiyinhuosite.shorten.domain.ShortLink;
import io.github.gaiyinhuosite.shorten.error.ApiException;
import io.github.gaiyinhuosite.shorten.id.Base62;
import io.github.gaiyinhuosite.shorten.id.SnowflakeIdGenerator;
import io.github.gaiyinhuosite.shorten.ratelimit.RateLimitDecision;
import io.github.gaiyinhuosite.shorten.ratelimit.SlidingWindowRateLimiter;
import io.github.gaiyinhuosite.shorten.repo.ShortLinkRepository;
import io.github.gaiyinhuosite.shorten.web.dto.CreateLinkRequest;
import io.github.gaiyinhuosite.shorten.web.dto.LinkResponse;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.regex.Pattern;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class LinkService {

    private static final int ALLOCATE_ATTEMPTS = 5;
    private static final Pattern CUSTOM_CODE = Pattern.compile(ShortenerLimits.CODE_PATTERN);

    private final ShortLinkRepository links;
    private final SnowflakeIdGenerator ids;
    private final SlidingWindowRateLimiter rateLimiter;
    private final ShortenerProperties properties;
    private final Clock clock;
    private final TransactionTemplate transactions;

    public LinkService(
            ShortLinkRepository links,
            SnowflakeIdGenerator ids,
            SlidingWindowRateLimiter rateLimiter,
            ShortenerProperties properties,
            Clock clock,
            PlatformTransactionManager transactionManager) {
        this.links = links;
        this.ids = ids;
        this.rateLimiter = rateLimiter;
        this.properties = properties;
        this.clock = clock;
        this.transactions = new TransactionTemplate(transactionManager);
    }

    public LinkResponse create(CreateLinkRequest request, String clientIp) {
        String url = UrlPolicy.canonicalize(request.url());
        Instant now = clock.instant();
        Instant expiresAt = resolveExpiry(request, now);
        if (request.customCode() != null) {
            checkCustomCode(request.customCode());
        }
        RateLimitDecision decision = rateLimiter.tryAcquire(ClientAddresses.normalize(clientIp));
        if (!decision.allowed()) {
            throw ApiException.rateLimited(Duration.ofMillis(decision.retryAfterMillis()));
        }
        if (request.customCode() != null) {
            return insertCustom(request.customCode(), url, now, expiresAt);
        }
        return insertGenerated(url, now, expiresAt);
    }

    @Transactional
    public void delete(String code) {
        ShortLink link = links.findByCode(code).filter(ShortLink::isActive).orElseThrow(() -> ApiException.notFound(code));
        link.deactivate();
    }

    private LinkResponse insertCustom(String code, String url, Instant createdAt, Instant expiresAt) {
        if (links.existsByCode(code)) {
            throw ApiException.taken();
        }
        long id = ids.nextId();
        Optional<ShortLink> saved = insert(new ShortLink(id, code, url, createdAt, expiresAt));
        if (saved.isEmpty()) {
            throw ApiException.taken();
        }
        return toResponse(saved.get());
    }

    private LinkResponse insertGenerated(String url, Instant createdAt, Instant expiresAt) {
        for (int attempt = 0; attempt < ALLOCATE_ATTEMPTS; attempt++) {
            long id = ids.nextId();
            String code = Base62.encode(id);
            Optional<ShortLink> saved = insert(new ShortLink(id, code, url, createdAt, expiresAt));
            if (saved.isPresent()) {
                return toResponse(saved.get());
            }
        }
        throw new IllegalStateException("could not allocate a short code");
    }

    private Optional<ShortLink> insert(ShortLink link) {
        try {
            ShortLink saved = transactions.execute(status -> links.saveAndFlush(link));
            return Optional.of(Objects.requireNonNull(saved, "saved link"));
        } catch (RuntimeException ex) {
            if (isUniqueConflict(ex)) {
                return Optional.empty();
            }
            throw ex;
        }
    }

    private static boolean isUniqueConflict(Throwable exception) {
        Throwable current = exception;
        while (current != null) {
            if (current instanceof DataIntegrityViolationException || current instanceof ConstraintViolationException) {
                return true;
            }
            if (current instanceof SQLException sql && "23505".equals(sql.getSQLState())) {
                return true;
            }
            current = current.getCause();
        }
        return false;
    }

    private static void checkCustomCode(String code) {
        if (!CUSTOM_CODE.matcher(code).matches()) {
            throw ApiException.validation("customCode must be 3 to 32 letters or digits");
        }
    }

    private Instant resolveExpiry(CreateLinkRequest request, Instant now) {
        Long ttl = request.ttlSeconds();
        Instant expiresAt = request.expiresAt();
        if (ttl != null && expiresAt != null) {
            throw ApiException.validation("provide ttlSeconds or expiresAt, not both");
        }
        if (ttl != null) {
            if (ttl < 1L || ttl > ShortenerLimits.MAX_TTL_SECONDS) {
                throw ApiException.validation("ttlSeconds is out of range");
            }
            return now.plusSeconds(ttl);
        }
        if (expiresAt == null) {
            return null;
        }
        if (!expiresAt.isAfter(now)) {
            throw ApiException.validation("expiresAt must be in the future");
        }
        if (Duration.between(now, expiresAt).getSeconds() > ShortenerLimits.MAX_TTL_SECONDS) {
            throw ApiException.validation("expiresAt is too far in the future");
        }
        return expiresAt;
    }

    private LinkResponse toResponse(ShortLink link) {
        String shortUrl = shortUrl(link.getCode());
        return new LinkResponse(link.getCode(), link.getOriginalUrl(), shortUrl, link.getCreatedAt(), link.getExpiresAt());
    }

    private String shortUrl(String code) {
        String base = properties.getPublicBaseUrl().strip();
        while (base.endsWith("/")) {
            base = base.substring(0, base.length() - 1);
        }
        return base + "/r/" + code;
    }
}
