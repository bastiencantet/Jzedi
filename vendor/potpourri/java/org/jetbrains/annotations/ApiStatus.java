package org.jetbrains.annotations;

import static java.lang.annotation.ElementType.*;

import java.lang.annotation.Documented;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

public final class ApiStatus {
    private ApiStatus() {}

    @Documented
    @Retention(RetentionPolicy.CLASS)
    @Target({TYPE, ANNOTATION_TYPE, METHOD, CONSTRUCTOR, FIELD, PACKAGE})
    public @interface AvailableSince {
        String value();
    }

    @Documented
    @Retention(RetentionPolicy.CLASS)
    @Target({TYPE, ANNOTATION_TYPE, METHOD, CONSTRUCTOR, FIELD, PACKAGE})
    public @interface Experimental {}

    @Documented
    @Retention(RetentionPolicy.CLASS)
    @Target({TYPE, ANNOTATION_TYPE, METHOD, CONSTRUCTOR, FIELD, PACKAGE})
    public @interface Internal {}

    @Documented
    @Retention(RetentionPolicy.CLASS)
    @Target({TYPE, METHOD})
    public @interface NonExtendable {}

    @Documented
    @Retention(RetentionPolicy.CLASS)
    @Target({TYPE, ANNOTATION_TYPE, METHOD, CONSTRUCTOR, FIELD, PACKAGE})
    public @interface Obsolete {
        String since() default "";
    }

    @Documented
    @Retention(RetentionPolicy.CLASS)
    @Target({TYPE, METHOD})
    public @interface OverrideOnly {}

    @Documented
    @Retention(RetentionPolicy.CLASS)
    @Target({TYPE, ANNOTATION_TYPE, METHOD, CONSTRUCTOR, FIELD, PACKAGE})
    public @interface ScheduledForRemoval {
        String inVersion() default "";
    }
}
