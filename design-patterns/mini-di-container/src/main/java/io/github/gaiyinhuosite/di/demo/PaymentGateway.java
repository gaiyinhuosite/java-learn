package io.github.gaiyinhuosite.di.demo;

/** Charges a positive amount in cents and returns the processor id. */
public interface PaymentGateway {

    String charge(long cents);
}
