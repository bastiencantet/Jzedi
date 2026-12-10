package com.intellij.openapi.components;

public final class ServicesKt {
    private ServicesKt() {}
    public static IllegalStateException serviceNotFoundError(ComponentManager manager, Class<?> type) {
        return new IllegalStateException("Missing service " + type.getName() + " in " + manager.getClass().getName());
    }
}
