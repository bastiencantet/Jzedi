package com.intellij.patterns;

import com.intellij.util.ProcessingContext;
import java.util.Objects;

public abstract class InitialPatternCondition<T> {
    private final Class<T> acceptedClass;

    protected InitialPatternCondition(Class<T> acceptedClass) {
        this.acceptedClass = Objects.requireNonNull(acceptedClass);
    }

    public Class<T> getAcceptedClass() { return acceptedClass; }

    public boolean accepts(Object value, ProcessingContext context) {
        return acceptedClass.isInstance(value);
    }

    public void append(StringBuilder output, String indent) {
        output.append(indent).append(acceptedClass.getSimpleName());
    }

    @Override public final String toString() {
        var result = new StringBuilder();
        append(result, "");
        return result.toString();
    }
}
