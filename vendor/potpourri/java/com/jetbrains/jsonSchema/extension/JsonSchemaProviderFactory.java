package com.jetbrains.jsonSchema.extension;

import com.intellij.openapi.project.PossiblyDumbAware;
import com.intellij.openapi.project.Project;
import java.util.List;

public interface JsonSchemaProviderFactory extends PossiblyDumbAware {
    List<JsonSchemaFileProvider> getProviders(Project project);
}
