package com.intellij.util.containers.hash;

public interface EqualityPolicy<T> {
    EqualityPolicy<?> IDENTITY = new EqualityPolicy<Object>() {
        public int getHashCode(Object value) { return System.identityHashCode(value); }
        public boolean isEqual(Object left, Object right) { return left == right; }
    };
    EqualityPolicy<?> CANONICAL = new EqualityPolicy<Object>() {
        public int getHashCode(Object value) { return java.util.Objects.hashCode(value); }
        public boolean isEqual(Object left, Object right) { return java.util.Objects.equals(left, right); }
    };

    int getHashCode(T value);
    boolean isEqual(T left, T right);
}
