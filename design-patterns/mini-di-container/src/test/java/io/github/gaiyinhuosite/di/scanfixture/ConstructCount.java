package io.github.gaiyinhuosite.di.scanfixture;

import io.github.gaiyinhuosite.di.annotation.Component;
import java.util.concurrent.atomic.AtomicInteger;

@Component
public final class ConstructCount {

    public static final AtomicInteger CONSTRUCTIONS = new AtomicInteger();

    public ConstructCount() {
        CONSTRUCTIONS.incrementAndGet();
    }
}
