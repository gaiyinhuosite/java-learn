package io.github.gaiyinhuosite.order;

/** Condition on a legal edge. Throwing rejects the transition without writing it. */
@FunctionalInterface
interface TransitionGuard {

    void check(Order order, TransitionWork work);
}
