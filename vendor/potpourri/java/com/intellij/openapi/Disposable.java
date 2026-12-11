package com.intellij.openapi;

public interface Disposable {
    void dispose();

    interface Default extends Disposable {
        @Override default void dispose() {}
    }
}
