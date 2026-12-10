package com.jetbrains.jsonSchema;

public record UserDefinedJsonSchemaConfiguration(String schemaPath) {
    public UserDefinedJsonSchemaConfiguration {
        if (schemaPath == null || schemaPath.isBlank())
            throw new IllegalArgumentException("Expected a schema path");
    }
}
