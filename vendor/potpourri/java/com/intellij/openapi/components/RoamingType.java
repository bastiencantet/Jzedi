package com.intellij.openapi.components;

public enum RoamingType {
    DISABLED, LOCAL, PER_OS, DEFAULT;

    public boolean canBeMigrated() { return this != DISABLED; }
    public boolean isRoamable() { return this == DEFAULT || this == PER_OS; }
    public boolean isOsSpecific() { return this == PER_OS; }
}
