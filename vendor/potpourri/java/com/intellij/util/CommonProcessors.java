package com.intellij.util;

import java.util.ArrayList;
import java.util.Collection;

public final class CommonProcessors {
    public static <T> Processor<T> notNullProcessor(Processor<? super T> out) { return item -> item == null || out.process(item); }
    public static <T> Processor<T> processAll(Consumer<? super T> action) {
        return value -> { action.consume(value); return true; };
    }
    public static <T> Processor<T> alwaysFalse() { return value -> false; }
    public static <T> Processor<T> alwaysTrue() { return value -> true; }

    public static class CollectProcessor<T> implements Processor<T> {
        private final Collection<T> results;
        public CollectProcessor() { this(new ArrayList<>()); }
        public CollectProcessor(Collection<T> results) { this.results = results; }
        protected boolean accept(T value) { return true; }
        @Override public boolean process(T value) { if (accept(value)) results.add(value); return true; }
        public Collection<T> getResults() { return results; }
        public T[] toArray(T[] array) { return results.toArray(array); }
    }

    public abstract static class FindProcessor<T> implements Processor<T> {
        private T found;
        protected abstract boolean accept(T value);
        public boolean isFound() { return found != null; }
        public T getFoundValue() { return found; }
        public T reset() { T previous = found; found = null; return previous; }
        @Override public boolean process(T value) {
            if (!accept(value)) return true;
            found = value;
            return false;
        }
    }

    public static class FindFirstProcessor<T> extends FindProcessor<T> {
        @Override protected boolean accept(T value) { return true; }
    }
}
