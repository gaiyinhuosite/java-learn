package io.github.gaiyinhuosite.di;

/**
 * One registered bean. {@code preset} is an object supplied by the caller; those beans are not
 * constructed, injected, or destroyed by the container. Equality is identity: the definition
 * instance is the singleton cache key.
 */
final class BeanDefinition {

    final Class<?> impl;
    final String qualifier;
    final Scope scope;
    final Object preset;

    BeanDefinition(Class<?> impl, String qualifier, Scope scope, Object preset) {
        this.impl = impl;
        this.qualifier = qualifier;
        this.scope = scope;
        this.preset = preset;
    }

    String display() {
        if (qualifier == null) {
            return impl.getSimpleName();
        }
        return impl.getSimpleName() + "#" + qualifier;
    }

    enum Scope {
        SINGLETON,
        PROTOTYPE
    }
}
