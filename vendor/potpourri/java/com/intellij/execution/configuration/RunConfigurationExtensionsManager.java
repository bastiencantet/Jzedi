package com.intellij.execution.configuration;

import com.intellij.execution.configurations.RunConfigurationBase;
import com.intellij.openapi.extensions.ExtensionPointName;
import kotlin.Unit;
import kotlin.jvm.functions.Function1;

public class RunConfigurationExtensionsManager<C extends RunConfigurationBase<?>,
        E extends RunConfigurationExtensionBase<C>> {
    private final ExtensionPointName<E> extensionPoint;

    public RunConfigurationExtensionsManager(ExtensionPointName<E> extensionPoint) {
        this.extensionPoint = extensionPoint;
    }

    public final ExtensionPointName<E> getExtensionPoint() { return extensionPoint; }

    protected final void processApplicableExtensions(C configuration, Function1<? super E, Unit> operation) {
        for (var extension : extensionPoint.getExtensionList()) {
            if (extension.isApplicableFor(configuration)) operation.invoke(extension);
        }
    }
}
