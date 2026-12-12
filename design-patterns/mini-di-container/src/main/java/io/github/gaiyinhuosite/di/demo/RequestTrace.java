package io.github.gaiyinhuosite.di.demo;

import io.github.gaiyinhuosite.di.annotation.Component;
import io.github.gaiyinhuosite.di.annotation.PostConstruct;
import io.github.gaiyinhuosite.di.annotation.PreDestroy;
import io.github.gaiyinhuosite.di.annotation.Prototype;
import java.util.concurrent.atomic.AtomicInteger;

/** A new trace on every {@code get}. Closed with the other beans, newest first. */
@Component
@Prototype
public final class RequestTrace {

    private static final AtomicInteger NEXT = new AtomicInteger();

    private final int id = NEXT.incrementAndGet();

    public int id() {
        return id;
    }

    @PostConstruct
    public void open() {
        System.out.println("init request " + id);
    }

    @PreDestroy
    public void close() {
        System.out.println("close request " + id);
    }
}
