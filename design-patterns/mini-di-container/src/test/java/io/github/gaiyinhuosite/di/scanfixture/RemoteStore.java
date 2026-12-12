package io.github.gaiyinhuosite.di.scanfixture;

import io.github.gaiyinhuosite.di.annotation.Component;

@Component("remote")
public final class RemoteStore implements Store {

    @Override
    public String id() {
        return "remote";
    }
}
