package com.intellij.execution.services;

/** Identifies the Services contributor that owns an add-service action. */
public interface ServiceViewAddActionContributor {
    Class<?> getContributorClass();
}
