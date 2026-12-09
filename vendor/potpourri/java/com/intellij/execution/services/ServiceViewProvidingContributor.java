package com.intellij.execution.services;

public interface ServiceViewProvidingContributor<T, S> extends ServiceViewContributor<T> {
    S asService();
}
