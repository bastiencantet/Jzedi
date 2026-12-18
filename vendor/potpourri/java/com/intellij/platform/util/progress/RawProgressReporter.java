package com.intellij.platform.util.progress;

public interface RawProgressReporter {
    default void text(String text) {}
    default void details(String details) {}
    default void fraction(Double fraction) {}
}
