package io.github.gaiyinhuosite.orm;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Marks the single primary-key field. {@code autoIncrement} defaults to true. A generated key
 * must be {@link Integer} or {@link Long}; {@code null} means the database assigns it and the
 * insert writes that value back onto the instance. Primitive ids cannot represent "not set".
 */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.FIELD)
public @interface Id {

    boolean autoIncrement() default true;
}
