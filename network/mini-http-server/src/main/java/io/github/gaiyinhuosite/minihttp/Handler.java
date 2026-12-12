package io.github.gaiyinhuosite.minihttp;

/**
 * Handles one request after routing. Throw to let the exception middleware turn the call into 500.
 */
@FunctionalInterface
public interface Handler {

    void handle(Exchange exchange) throws Exception;
}
