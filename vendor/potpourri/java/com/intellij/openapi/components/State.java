package com.intellij.openapi.components;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.TYPE)
public @interface State {
    String name();
    Storage[] storages() default {};
    boolean externalStorageOnly() default false;
    boolean getStateRequiresEdt() default false;
}
