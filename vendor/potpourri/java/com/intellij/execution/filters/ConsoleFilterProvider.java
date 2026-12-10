package com.intellij.execution.filters;

import com.intellij.openapi.extensions.ExtensionPointName;
import com.intellij.openapi.project.Project;

public interface ConsoleFilterProvider {
    ExtensionPointName<ConsoleFilterProvider> FILTER_PROVIDERS = new ExtensionPointName<>("com.intellij.consoleFilterProvider", ConsoleFilterProvider.class);
    Filter[] getDefaultFilters(Project project);
}
