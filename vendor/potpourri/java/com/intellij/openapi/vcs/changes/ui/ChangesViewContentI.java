package com.intellij.openapi.vcs.changes.ui;

public interface ChangesViewContentI {
    <T> T getActiveComponent(Class<T> type);
}
