package io.github.gaiyinhuosite.di.annotation;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Records invocation count and total nanoseconds on the container's {@code TimingInterceptor}.
 * The timer sits inside {@link Intercepted} interceptors and outside the target method.
 * The annotation may live on the implementation or on the interface method.
 */
@Documented
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.METHOD)
public @interface Timed {
}
