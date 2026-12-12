package io.github.gaiyinhuosite.di.scanfixture;

import io.github.gaiyinhuosite.di.annotation.Component;
import io.github.gaiyinhuosite.di.annotation.Qualifier;

@Component
@Qualifier("slow")
public final class SlowShipping implements Shipping {

    @Override
    public String mode() {
        return "slow";
    }
}
