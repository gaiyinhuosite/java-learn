package io.github.gaiyinhuosite.di.demo;

import io.github.gaiyinhuosite.di.annotation.Component;
import io.github.gaiyinhuosite.di.annotation.PostConstruct;
import io.github.gaiyinhuosite.di.annotation.PreDestroy;
import io.github.gaiyinhuosite.di.annotation.Qualifier;
import io.github.gaiyinhuosite.di.annotation.Singleton;
import io.github.gaiyinhuosite.di.annotation.Timed;

/** Card processor selected with {@code @Qualifier("card")}. */
@Component
@Singleton
@Qualifier("card")
public final class CardPayment implements PaymentGateway {

    @PostConstruct
    public void connect() {
        System.out.println("init card");
    }

    @PreDestroy
    public void disconnect() {
        System.out.println("close card");
    }

    @Override
    @Timed
    public String charge(long cents) {
        return "ch_" + cents;
    }
}
