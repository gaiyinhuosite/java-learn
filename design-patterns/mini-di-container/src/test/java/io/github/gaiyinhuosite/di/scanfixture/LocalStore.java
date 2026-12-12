package io.github.gaiyinhuosite.di.scanfixture;

import io.github.gaiyinhuosite.di.annotation.Component;

@Component("local")
public final class LocalStore implements Store {

    @Override
    public String id() {
        return "local";
    }
}
