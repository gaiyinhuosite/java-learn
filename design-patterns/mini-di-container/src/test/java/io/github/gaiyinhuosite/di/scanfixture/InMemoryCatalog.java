package io.github.gaiyinhuosite.di.scanfixture;

import io.github.gaiyinhuosite.di.annotation.Component;

@Component
public final class InMemoryCatalog implements CatalogApi {

    @Override
    public String name() {
        return "memory";
    }
}
