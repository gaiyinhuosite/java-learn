package io.github.gaiyinhuosite.shorten.domain;

import io.github.gaiyinhuosite.shorten.ShortenerLimits;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.time.Instant;

@Entity
@Table(
        name = "click_events",
        indexes = {@Index(name = "idx_clicks_link_time", columnList = "link_id,clicked_at")})
public class ClickEvent {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "link_id", nullable = false)
    private ShortLink link;

    @Column(nullable = false)
    private Instant clickedAt;

    @Column(length = ShortenerLimits.MAX_REFERRER_LENGTH)
    private String referrer;

    @Column(length = ShortenerLimits.MAX_USER_AGENT_LENGTH)
    private String userAgent;

    @Column(nullable = false, length = 64)
    private String ipHash;

    protected ClickEvent() {
    }

    public ClickEvent(ShortLink link, Instant clickedAt, String referrer, String userAgent, String ipHash) {
        this.link = link;
        this.clickedAt = clickedAt;
        this.referrer = referrer;
        this.userAgent = userAgent;
        this.ipHash = ipHash;
    }

    public Long getId() {
        return id;
    }

    public Instant getClickedAt() {
        return clickedAt;
    }

    public String getReferrer() {
        return referrer;
    }

    public String getUserAgent() {
        return userAgent;
    }

    public String getIpHash() {
        return ipHash;
    }
}
