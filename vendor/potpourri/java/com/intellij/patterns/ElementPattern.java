package com.intellij.patterns;

import com.intellij.util.ProcessingContext;

public interface ElementPattern<T> {
    boolean accepts(Object value);
    boolean accepts(Object value, ProcessingContext context);
    ElementPatternCondition<T> getCondition();
}
