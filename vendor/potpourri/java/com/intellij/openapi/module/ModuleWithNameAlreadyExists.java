package com.intellij.openapi.module;

public class ModuleWithNameAlreadyExists extends Exception {
    private final String moduleName;

    public ModuleWithNameAlreadyExists(String moduleName, String message) {
        super(message);
        this.moduleName = moduleName;
    }

    public String getModuleName() { return moduleName; }
}
