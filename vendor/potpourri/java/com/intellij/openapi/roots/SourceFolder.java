package com.intellij.openapi.roots;

public interface SourceFolder extends ContentFolder {
    boolean isTestSource();
    String getPackagePrefix();
    void setPackagePrefix(String prefix);
}
