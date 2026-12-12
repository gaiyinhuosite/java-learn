package io.github.gaiyinhuosite.di.scanfixture;

import io.github.gaiyinhuosite.di.annotation.Component;
import io.github.gaiyinhuosite.di.annotation.Qualifier;

@Component("ignored")
@Qualifier("kept")
public final class Kept implements Marker {

    @Override
    public String id() {
        return "kept";
    }
}
