package kotlin.annotation;

/** Compile-time signature only. The runtime supplies this type from kotlin-stdlib. */
public @interface Target { AnnotationTarget[] allowedTargets(); }
