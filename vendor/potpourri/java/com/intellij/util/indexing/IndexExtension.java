package com.intellij.util.indexing;

import com.intellij.util.io.DataExternalizer;
import com.intellij.util.io.KeyDescriptor;

public abstract class IndexExtension<K,V,D> {
    public abstract IndexId<K,V> getName();
    public abstract DataIndexer<K,V,D> getIndexer();
    public abstract KeyDescriptor<K> getKeyDescriptor();
    public abstract DataExternalizer<V> getValueExternalizer();
    public abstract int getVersion();
}
