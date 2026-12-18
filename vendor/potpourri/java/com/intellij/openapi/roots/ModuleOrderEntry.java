package com.intellij.openapi.roots;

import com.intellij.openapi.module.Module;

public interface ModuleOrderEntry extends ExportableOrderEntry {
    Module getModule();
    String getModuleName();
    boolean isProductionOnTestDependency();
    void setProductionOnTestDependency(boolean value);
}
