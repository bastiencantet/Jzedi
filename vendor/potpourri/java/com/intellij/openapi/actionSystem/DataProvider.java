package com.intellij.openapi.actionSystem;

@FunctionalInterface
public interface DataProvider {
    Object getData(String dataId);
}
