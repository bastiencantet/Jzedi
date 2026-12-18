package com.intellij.util.indexing;

import com.intellij.util.io.DataExternalizer;
import com.intellij.util.io.VoidDataExternalizer;

public abstract class ScalarIndexExtension<K> extends FileBasedIndexExtension<K,Void> {
    @Override public final DataExternalizer<Void> getValueExternalizer() { return VoidDataExternalizer.INSTANCE; }
}
