package com.intellij.openapi.options;

public interface SearchableConfigurable extends ConfigurableWithId {
    default Runnable enableSearch(String option) { return null; }
    default Class<?> getOriginalClass() { return getClass(); }
}
