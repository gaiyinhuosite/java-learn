package io.github.gaiyinhuosite.orm;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Maps a field to a column. A blank {@code name} uses the field name. Fields with neither
 * {@link Column} nor {@link Id} are ignored, so a scratch field stays in memory only.
 */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.FIELD)
public @interface Column {

    String name() default "";

    boolean nullable() default true;

    boolean unique() default false;
}
