package io.github.gaiyinhuosite.order.event;

/** What to do when a listener throws. The order status is already committed either way. */
public enum PublishPolicy {
    /** Record the failure and keep calling the remaining listeners. */
    ISOLATE,
    /** Record every failure, call the remaining listeners, then throw. */
    RECORD_AND_THROW
}
