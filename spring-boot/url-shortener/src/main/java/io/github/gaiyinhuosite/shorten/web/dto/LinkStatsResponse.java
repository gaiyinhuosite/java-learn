package io.github.gaiyinhuosite.shorten.web.dto;

import java.time.Instant;
import java.util.List;

public record LinkStatsResponse(
        String code,
        String url,
        Instant createdAt,
        Instant expiresAt,
        long totalClicks,
        long uniqueVisitors,
        List<ReferrerStat> topReferrers,
        List<ClickStat> recentClicks) {
}
