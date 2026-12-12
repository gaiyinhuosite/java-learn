package io.github.gaiyinhuosite.di.annotation;

import io.github.gaiyinhuosite.di.aop.MethodInterceptor;
import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Runs the method through the JDK dynamic-proxy chain when the bean is retrieved as a public
 * interface. {@link #value()} lists interceptor classes, outer to inner. A registered bean of
 * that class is reused; otherwise the class needs a no-arg constructor.
 */
@Documented
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.METHOD)
public @interface Intercepted {

    Class<? extends MethodInterceptor>[] value() default {};
}
