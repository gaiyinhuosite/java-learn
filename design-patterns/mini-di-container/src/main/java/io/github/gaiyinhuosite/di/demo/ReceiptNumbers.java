package io.github.gaiyinhuosite.di.demo;

import io.github.gaiyinhuosite.di.annotation.Component;
import io.github.gaiyinhuosite.di.annotation.PostConstruct;
import io.github.gaiyinhuosite.di.annotation.PreDestroy;
import io.github.gaiyinhuosite.di.annotation.Singleton;

/** Hands out receipt ids starting at 1001. */
@Component
@Singleton
public final class ReceiptNumbers {

    private long next = 1000L;

    @PostConstruct
    public void open() {
        System.out.println("init numbers");
    }

    @PreDestroy
    public void close() {
        System.out.println("close numbers");
    }

    public long next() {
        next++;
        return next;
    }
}
