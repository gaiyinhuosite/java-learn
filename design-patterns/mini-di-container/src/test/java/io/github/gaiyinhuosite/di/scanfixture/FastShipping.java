package io.github.gaiyinhuosite.di.scanfixture;

import io.github.gaiyinhuosite.di.annotation.Component;
import io.github.gaiyinhuosite.di.annotation.Qualifier;

@Component
@Qualifier("fast")
public final class FastShipping implements Shipping {

    @Override
    public String mode() {
        return "fast";
    }
}
