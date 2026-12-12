package io.github.gaiyinhuosite.shorten.web.dto;

import java.time.Instant;

public record ClickStat(Instant clickedAt, String referrer, String userAgent, String ipHash) {
}
