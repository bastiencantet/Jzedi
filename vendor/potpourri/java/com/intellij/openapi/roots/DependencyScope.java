package com.intellij.openapi.roots;

import org.jdom.Element;

public enum DependencyScope {
    COMPILE("Compile", 15),
    TEST("Test", 12),
    RUNTIME("Runtime", 10),
    PROVIDED("Provided", 13);

    public static final String SCOPE_ATTR = "scope";
    private final String displayName;
    private final int useCases;

    DependencyScope(String displayName, int useCases) {
        this.displayName = displayName;
        this.useCases = useCases;
    }
    public String getDisplayName() { return displayName; }
    public boolean isForProductionCompile() { return (useCases & 1) != 0; }
    public boolean isForProductionRuntime() { return (useCases & 2) != 0; }
    public boolean isForTestCompile() { return (useCases & 4) != 0; }
    public boolean isForTestRuntime() { return (useCases & 8) != 0; }
    public boolean coversUseCasesOf(DependencyScope other) { return (useCases & other.useCases) == other.useCases; }
    public static DependencyScope coveringUseCasesOf(DependencyScope first, DependencyScope second) {
        if (first.coversUseCasesOf(second)) return first;
        if (second.coversUseCasesOf(first)) return second;
        return COMPILE;
    }
    public static DependencyScope readExternal(Element element) {
        String value = element.getAttributeValue(SCOPE_ATTR);
        if (value != null) {
            for (var scope : values()) if (scope.name().equals(value)) return scope;
        }
        return COMPILE;
    }
    public void writeExternal(Element element) {
        element.setAttribute(SCOPE_ATTR, name());
    }
    @Override public String toString() { return displayName; }
}
