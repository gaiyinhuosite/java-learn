package io.github.gaiyinhuosite.di.demo;

import io.github.gaiyinhuosite.di.annotation.Component;
import io.github.gaiyinhuosite.di.annotation.PostConstruct;
import io.github.gaiyinhuosite.di.annotation.PreDestroy;
import io.github.gaiyinhuosite.di.annotation.Qualifier;
import io.github.gaiyinhuosite.di.annotation.Singleton;

/**
 * Second {@link PaymentGateway}. The demo checkout asks for {@code card}, so this bean is
 * registered by the scan and not created.
 */
@Component
@Singleton
@Qualifier("wallet")
public final class WalletPayment implements PaymentGateway {

    @PostConstruct
    public void connect() {
        System.out.println("init wallet");
    }

    @PreDestroy
    public void disconnect() {
        System.out.println("close wallet");
    }

    @Override
    public String charge(long cents) {
        return "wa_" + cents;
    }
}
