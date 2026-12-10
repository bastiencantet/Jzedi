package com.intellij.psi.util;

@FunctionalInterface
public interface CachedValueProvider<T> {
    Result<T> compute();

    final class Result<T> {
        private final T value;
        private final Object[] dependencies;

        public Result(T value, Object... dependencies) {
            this.value = value;
            this.dependencies = dependencies.clone();
        }

        public static <T> Result<T> create(T value, Object... dependencies) {
            return new Result<>(value, dependencies);
        }

        public T getValue() { return value; }

        public Object[] getDependencyItems() { return dependencies.clone(); }
    }
}
