package com.intellij.util;

import java.util.Collection;
import java.util.function.Predicate;

public final class Processors {
    public static <T> Processor<T> filter(Processor<? super T> output, Predicate<? super T> predicate) {
        return value -> !predicate.test(value) || output.process(value);
    }
    public static <T,S> Processor<S> map(Processor<? super T> output, Function<? super S, ? extends T> transform) {
        return value -> output.process(transform.fun(value));
    }
    public static <T> Processor<T> cancelableCollectProcessor(Collection<T> values) {
        return value -> {
            com.intellij.openapi.progress.ProgressManager.checkCanceled();
            values.add(value);
            return true;
        };
    }
}
