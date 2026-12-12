package io.github.gaiyinhuosite.log;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class PathNormalizerTest {

    @Test
    void replacesNumericAndUuidSegmentsOnly() {
        assertEquals("/api/users/{id}", PathNormalizer.normalize("/api/users/42"));
        assertEquals("/api/users/{id}/orders/{id}", PathNormalizer.normalize("/api/users/42/orders/7"));
        assertEquals(
                "/api/orders/{id}",
                PathNormalizer.normalize("/api/orders/550e8400-e29b-41d4-a716-446655440000"));
        assertEquals("/api/orders/{id}", PathNormalizer.normalize("/api/orders/550E8400-E29B-41D4-A716-446655440000"));
        assertEquals("/health", PathNormalizer.normalize("/health"));
        assertEquals("/api/v1/items", PathNormalizer.normalize("/api/v1/items"));
        assertEquals("/api/users/12a", PathNormalizer.normalize("/api/users/12a"));
        assertEquals("/api/users/{id}/", PathNormalizer.normalize("/api/users/1/"));
        assertEquals("/", PathNormalizer.normalize("/"));
        assertEquals("/{id}", PathNormalizer.normalize("/42"));
    }

    @Test
    void extractDropsQueryFragmentAndUrlHostWithoutDecoding() {
        assertEquals("/api/users/5", PathNormalizer.extract("https://example.com/api/users/5?x=1#top"));
        assertEquals("/api/users/5", PathNormalizer.extract("/api/users/5?x=1"));
        assertEquals("/api/users/%31", PathNormalizer.extract("/api/users/%31"));
        assertEquals("", PathNormalizer.extract("health"));
        assertEquals("", PathNormalizer.extract("https://example.com"));
        assertEquals("", PathNormalizer.extract(null));
    }
}
