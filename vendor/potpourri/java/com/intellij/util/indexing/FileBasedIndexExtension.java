package com.intellij.util.indexing;

import com.intellij.openapi.extensions.ExtensionPointName;

public abstract class FileBasedIndexExtension<K,V> extends IndexExtension<K,V,FileContent> {
    public static final ExtensionPointName<FileBasedIndexExtension<?,?>> EXTENSION_POINT_NAME =
            ExtensionPointName.create("com.intellij.fileBasedIndex");
    @Override public abstract ID<K,V> getName();
    public abstract FileBasedIndex.InputFilter getInputFilter();
    public abstract boolean dependsOnFileContent();
    public boolean indexDirectories() { return false; }
    public int getCacheSize() { return 64; }
    public boolean keyIsUniqueForIndexedFile() { return false; }
    public boolean canBeShared() { return false; }
    public boolean hasSnapshotMapping() { return false; }
}
