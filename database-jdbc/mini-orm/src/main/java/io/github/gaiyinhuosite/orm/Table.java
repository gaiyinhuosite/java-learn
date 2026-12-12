package io.github.gaiyinhuosite.orm;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Maps a class to a table. {@code name} must be a plain identifier: a letter or underscore,
 * then letters, digits, or underscores, at most 63 characters. The name is quoted in SQL.
 */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.TYPE)
public @interface Table {

    String name();
}
