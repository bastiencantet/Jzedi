package com.intellij.patterns;

import com.intellij.util.ProcessingContext;
import java.util.function.BiPredicate;

public abstract class PatternCondition<T> {
    private final String debugMethodName;

    public PatternCondition(String debugMethodName) {
        this.debugMethodName = debugMethodName;
    }

    public String getDebugMethodName() { return debugMethodName; }

    public abstract boolean accepts(T value, ProcessingContext context);

    static <T> PatternCondition<T> testing(String name, BiPredicate<T, ProcessingContext> condition) {
        return new PatternCondition<>(name) {
            @Override public boolean accepts(T value, ProcessingContext context) {
                return condition.test(value, context);
            }
        };
    }

    public void append(StringBuilder output, String indent) {
        output.append(indent).append(debugMethodName);
    }

    @Override public String toString() {
        var result = new StringBuilder();
        append(result, "");
        return result.toString();
    }
}
