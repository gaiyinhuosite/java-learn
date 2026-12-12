package io.github.gaiyinhuosite.di.annotation;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * A new instance on every {@code get}. The container still runs {@code @PreDestroy} for each
 * one it created, in reverse creation order, when it closes. Mutually exclusive with
 * {@link Singleton}.
 */
@Documented
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.TYPE)
public @interface Prototype {
}
