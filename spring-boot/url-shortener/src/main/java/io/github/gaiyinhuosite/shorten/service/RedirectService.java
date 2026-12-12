package io.github.gaiyinhuosite.shorten.service;

import io.github.gaiyinhuosite.shorten.ShortenerLimits;
import io.github.gaiyinhuosite.shorten.domain.ClickEvent;
import io.github.gaiyinhuosite.shorten.domain.ShortLink;
import io.github.gaiyinhuosite.shorten.error.ApiException;
import io.github.gaiyinhuosite.shorten.hash.IpHasher;
import io.github.gaiyinhuosite.shorten.repo.ClickEventRepository;
import io.github.gaiyinhuosite.shorten.repo.ShortLinkRepository;
import java.net.URI;
import java.time.Clock;
import java.time.Instant;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class RedirectService {

    private final ShortLinkRepository links;
    private final ClickEventRepository clicks;
    private final IpHasher ipHasher;
    private final Clock clock;

    public RedirectService(
            ShortLinkRepository links, ClickEventRepository clicks, IpHasher ipHasher, Clock clock) {
        this.links = links;
        this.clicks = clicks;
        this.ipHasher = ipHasher;
        this.clock = clock;
    }

    @Transactional
    public URI follow(String code, String referrer, String userAgent, String clientIp) {
        ShortLink link = links.findByCode(code).orElseThrow(() -> ApiException.notFound(code));
        if (!link.isActive()) {
            throw ApiException.notFound(code);
        }
        Instant now = clock.instant();
        if (link.getExpiresAt() != null && !link.getExpiresAt().isAfter(now)) {
            throw ApiException.gone();
        }
        clicks.save(new ClickEvent(
                link,
                now,
                TextClip.clip(referrer, ShortenerLimits.MAX_REFERRER_LENGTH),
                TextClip.clip(userAgent, ShortenerLimits.MAX_USER_AGENT_LENGTH),
                ipHasher.hash(ClientAddresses.normalize(clientIp))));
        return URI.create(link.getOriginalUrl());
    }
}
