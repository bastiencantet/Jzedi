package com.intellij.openapi.components;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

@Retention(RetentionPolicy.RUNTIME)
@Target({})
public @interface Storage {
    String value() default "";
    String file() default "";
    boolean deprecated() default false;
    RoamingType roamingType() default RoamingType.DEFAULT;
    boolean exclusive() default false;
    boolean exportable() default false;
    boolean usePathMacroManager() default true;
}
