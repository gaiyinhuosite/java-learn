package io.github.gaiyinhuosite.shorten.domain;

import io.github.gaiyinhuosite.shorten.ShortenerLimits;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.PostLoad;
import jakarta.persistence.PostPersist;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;
import jakarta.persistence.UniqueConstraint;
import java.time.Instant;
import org.springframework.data.domain.Persistable;

@Entity
@Table(
        name = "short_links",
        uniqueConstraints = @UniqueConstraint(name = "uk_short_links_code", columnNames = {"code"}))
public class ShortLink implements Persistable<Long> {

    @Id
    private Long id;

    @Column(nullable = false, length = ShortenerLimits.MAX_CODE_LENGTH)
    private String code;

    @Column(nullable = false, length = ShortenerLimits.MAX_URL_LENGTH)
    private String originalUrl;

    @Column(nullable = false)
    private Instant createdAt;

    private Instant expiresAt;

    @Column(nullable = false)
    private boolean active = true;

    @Transient
    private boolean newEntity = true;

    protected ShortLink() {
    }

    public ShortLink(long id, String code, String originalUrl, Instant createdAt, Instant expiresAt) {
        this.id = id;
        this.code = code;
        this.originalUrl = originalUrl;
        this.createdAt = createdAt;
        this.expiresAt = expiresAt;
        this.active = true;
        this.newEntity = true;
    }

    @Override
    public Long getId() {
        return id;
    }

    @Override
    public boolean isNew() {
        return newEntity;
    }

    @PostPersist
    @PostLoad
    void markNotNew() {
        this.newEntity = false;
    }

    public String getCode() {
        return code;
    }

    public String getOriginalUrl() {
        return originalUrl;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getExpiresAt() {
        return expiresAt;
    }

    public boolean isActive() {
        return active;
    }

    public void deactivate() {
        this.active = false;
    }
}
