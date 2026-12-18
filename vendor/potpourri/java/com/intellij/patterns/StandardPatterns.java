package com.intellij.patterns;

import com.intellij.openapi.util.Key;
import com.intellij.util.ProcessingContext;

public class StandardPatterns {
    public static StringPattern string() { return StringPattern.STRING_PATTERN; }

    public static <T> ObjectPattern.Capture<T> instanceOf(Class<T> type) {
        return new ObjectPattern.Capture<>(type);
    }

    public static ObjectPattern.Capture<Object> object() { return instanceOf(Object.class); }

    @SuppressWarnings("rawtypes")
    public static <T> ElementPattern save(Key<T> key) {
        return object().where("save", (value, context) -> {
            context.put((Object) key, value);
            return true;
        });
    }

    @SafeVarargs
    public static <E> ElementPattern<E> or(ElementPattern<? extends E>... alternatives) {
        var patterns = alternatives.clone();
        return composite((value, context) -> {
            for (var pattern : patterns) {
                if (pattern.accepts(value, context)) return true;
            }
            return false;
        });
    }

    @SafeVarargs
    public static <E> ElementPattern<E> and(ElementPattern<? extends E>... alternatives) {
        var patterns = alternatives.clone();
        return composite((value, context) -> {
            for (var pattern : patterns) {
                if (!pattern.accepts(value, context)) return false;
            }
            return true;
        });
    }

    public static <E> ObjectPattern.Capture<E> not(ElementPattern<E> pattern) {
        return composite((value, context) -> !pattern.accepts(value, context));
    }

    public static <E> ElementPattern<E> alwaysFalse() { return composite((value, context) -> false); }

    @SuppressWarnings("unchecked")
    private static <E> ObjectPattern.Capture<E> composite(java.util.function.BiPredicate<Object, ProcessingContext> condition) {
        return new ObjectPattern.Capture<>(new InitialPatternCondition<E>((Class<E>) Object.class) {
            @Override public boolean accepts(Object value, ProcessingContext context) {
                return condition.test(value, context);
            }
        });
    }
}
