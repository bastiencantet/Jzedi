package com.intellij.openapi.options;

public interface SchemeElement {
    void setGroupName(String name);
    String getKey();
    SchemeElement copy();
}
