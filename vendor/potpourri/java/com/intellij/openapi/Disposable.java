package com.intellij.openapi;

public interface Disposable {
    void dispose();

    interface Parent extends Disposable {
        void beforeTreeDispose();
    }

    interface Default extends Disposable {
        @Override default void dispose() {}
    }
}
