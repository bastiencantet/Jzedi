package com.intellij.ide.scratch;

import com.intellij.openapi.extensions.ExtensionPointName;

public abstract class RootType {
    public static final ExtensionPointName<RootType> ROOT_EP = new ExtensionPointName<>("com.intellij.scratch.rootType");
    private final String id, displayName;

    protected RootType(String id, String displayName) {
        this.id = java.util.Objects.requireNonNull(id);
        this.displayName = displayName;
    }

    public final String getId() { return id; }
    public final String getDisplayName() { return displayName; }

    public static <T extends RootType> T findByClass(Class<T> type) {
        T root = ROOT_EP.findExtension(type);
        if (root == null) throw new IllegalStateException("Scratch root is unavailable: " + type.getName());
        return root;
    }
}
