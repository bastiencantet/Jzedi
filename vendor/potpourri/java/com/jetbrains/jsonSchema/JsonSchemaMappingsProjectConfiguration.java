package com.jetbrains.jsonSchema;

import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.VirtualFile;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;

/** Explicit schema associations owned by one project. */
public final class JsonSchemaMappingsProjectConfiguration {
    private final ConcurrentHashMap<String, UserDefinedJsonSchemaConfiguration> mappings = new ConcurrentHashMap<>();

    public static JsonSchemaMappingsProjectConfiguration getInstance(Project project) {
        return project.getService(JsonSchemaMappingsProjectConfiguration.class);
    }

    public UserDefinedJsonSchemaConfiguration findMappingForFile(VirtualFile file) {
        return file == null || !file.isValid() ? null : mappings.get(file.getUrl());
    }

    public void setMappingForFile(VirtualFile file, UserDefinedJsonSchemaConfiguration configuration) {
        String url = Objects.requireNonNull(file).getUrl();
        if (configuration == null) mappings.remove(url);
        else mappings.put(url, configuration);
    }
}
