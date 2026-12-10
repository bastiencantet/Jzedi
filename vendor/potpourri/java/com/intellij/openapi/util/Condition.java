package com.intellij.openapi.util;

import java.util.function.Predicate;

@FunctionalInterface
public interface Condition<T> extends Predicate<T> {
    Condition<Object> NOT_NULL = new Condition<>() {
        @Override
        public boolean value(Object object) {
            return object != null;
        }

        @Override
        public String toString() {
            return "Condition.NOT_NULL";
        }
    };

    Condition<Object> TRUE = new Condition<>() {
        @Override
        public boolean value(Object object) {
            return true;
        }

        @Override
        public String toString() {
            return "Condition.TRUE";
        }
    };

    Condition<Object> FALSE = new Condition<>() {
        @Override
        public boolean value(Object object) {
            return false;
        }

        @Override
        public String toString() {
            return "Condition.FALSE";
        }
    };

    boolean value(T object);

    @Override
    default boolean test(T object) {
        return value(object);
    }
}
