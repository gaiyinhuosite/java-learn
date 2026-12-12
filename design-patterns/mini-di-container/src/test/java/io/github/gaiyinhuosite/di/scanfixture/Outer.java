package io.github.gaiyinhuosite.di.scanfixture;

import io.github.gaiyinhuosite.di.annotation.Component;

public class Outer {

    @Component
    public class Inner {

        public String id() {
            return "inner";
        }
    }
}
