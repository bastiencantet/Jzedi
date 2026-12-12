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

        public static <T> Result<T> create(T value, java.util.Collection<?> dependencies) {
            return new Result<>(value, dependencies.toArray());
        }

        public static <T> Result<T> createSingleDependency(T value, Object dependency) {
            return new Result<>(value, dependency);
        }

        public T getValue() { return value; }

        public Object[] getDependencyItems() { return dependencies.clone(); }
    }
}
