package io.github.gaiyinhuosite.shorten.service;

import io.github.gaiyinhuosite.shorten.config.ShortenerProperties;
import io.github.gaiyinhuosite.shorten.domain.ClickEvent;
import io.github.gaiyinhuosite.shorten.domain.ShortLink;
import io.github.gaiyinhuosite.shorten.error.ApiException;
import io.github.gaiyinhuosite.shorten.repo.ClickEventRepository;
import io.github.gaiyinhuosite.shorten.repo.ShortLinkRepository;
import io.github.gaiyinhuosite.shorten.web.dto.ClickStat;
import io.github.gaiyinhuosite.shorten.web.dto.LinkStatsResponse;
import io.github.gaiyinhuosite.shorten.web.dto.ReferrerStat;
import java.util.ArrayList;
import java.util.List;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class StatsService {

    private final ShortLinkRepository links;
    private final ClickEventRepository clicks;
    private final ShortenerProperties properties;

    public StatsService(ShortLinkRepository links, ClickEventRepository clicks, ShortenerProperties properties) {
        this.links = links;
        this.clicks = clicks;
        this.properties = properties;
    }

    @Transactional(readOnly = true)
    public LinkStatsResponse stats(String code) {
        ShortLink link = links.findByCode(code).filter(ShortLink::isActive).orElseThrow(() -> ApiException.notFound(code));
        long total = clicks.countByLinkId(link.getId());
        long unique = clicks.countDistinctVisitors(link.getId());
        List<ReferrerStat> top = new ArrayList<>();
        for (Object[] row : clicks.topReferrers(link.getId(), PageRequest.of(0, properties.getTopReferrers()))) {
            top.add(new ReferrerStat((String) row[0], asLong(row[1])));
        }
        List<ClickStat> recent = new ArrayList<>();
        for (ClickEvent click : clicks.findRecent(link.getId(), PageRequest.of(0, properties.getRecentClicks()))) {
            recent.add(new ClickStat(click.getClickedAt(), click.getReferrer(), click.getUserAgent(), click.getIpHash()));
        }
        return new LinkStatsResponse(
                link.getCode(),
                link.getOriginalUrl(),
                link.getCreatedAt(),
                link.getExpiresAt(),
                total,
                unique,
                List.copyOf(top),
                List.copyOf(recent));
    }

    private static long asLong(Object value) {
        if (!(value instanceof Number number)) {
            throw new IllegalStateException("expected a count");
        }
        return number.longValue();
    }
}
