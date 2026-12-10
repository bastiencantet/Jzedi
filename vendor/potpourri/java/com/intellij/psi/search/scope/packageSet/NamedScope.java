package com.intellij.psi.search.scope.packageSet;

import java.util.Objects;

public class NamedScope {
    private final String id;
    private final PackageSet value;

    public NamedScope(String id, PackageSet value) {
        this.id = Objects.requireNonNull(id);
        this.value = value;
    }

    public String getScopeId() { return id; }
    public String getPresentableName() { return id; }
    public PackageSet getValue() { return value; }
}
