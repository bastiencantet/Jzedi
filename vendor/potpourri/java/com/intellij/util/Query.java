package com.intellij.util;

import java.util.Collection;
import java.util.Iterator;
import java.util.function.Function;
import java.util.function.Predicate;

public interface Query<T> extends Iterable<T> {
    Collection<T> findAll();
    T findFirst();
    boolean forEach(Processor<? super T> processor);
    default T[] toArray(T[] array) { return findAll().toArray(array); }
    default boolean allMatch(Predicate<? super T> test) { return forEach((Processor<T>) test::test); }
    default boolean anyMatch(Predicate<? super T> test) { return !allMatch(test.negate()); }
    default <R> Query<R> mapping(Function<? super T, ? extends R> transform) {
        return AbstractQuery.from(out -> forEach((Processor<T>) value -> out.process(transform.apply(value))));
    }
    default Query<T> filtering(Predicate<? super T> test) {
        return AbstractQuery.from(out -> forEach((Processor<T>) value -> !test.test(value) || out.process(value)));
    }
    default <R> Query<R> flatMapping(Function<? super T, ? extends Query<? extends R>> transform) {
        return AbstractQuery.from(out -> forEach((Processor<T>) value -> transform.apply(value).forEach(out)));
    }
    default <R> Query<R> transforming(Function<? super T, ? extends Collection<? extends R>> transform) {
        return flatMapping(value -> new CollectionQuery<>(transform.apply(value)));
    }
    default Query<T> allowParallelProcessing() { return this; }
    default Iterable<T> asIterable() { return this; }
    @Override default Iterator<T> iterator() { return findAll().iterator(); }
}
