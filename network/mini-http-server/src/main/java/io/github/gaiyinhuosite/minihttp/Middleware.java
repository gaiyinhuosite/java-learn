package io.github.gaiyinhuosite.minihttp;

/**
 * One layer around the next handler. Call {@code next} to continue the chain.
 */
@FunctionalInterface
public interface Middleware {

    void handle(Exchange exchange, Handler next) throws Exception;
}
