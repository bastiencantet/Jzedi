package com.intellij.openapi.util;

@FunctionalInterface
public interface Expirable {
    boolean isExpired();
}
