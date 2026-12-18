package com.intellij.openapi.roots;

public interface ExportableOrderEntry extends OrderEntry {
    boolean isExported();
    void setExported(boolean exported);
    DependencyScope getScope();
    void setScope(DependencyScope scope);
}
