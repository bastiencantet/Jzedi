package com.intellij.psi.stubs;

import com.intellij.psi.PsiElement;

/** Receives occurrences emitted by a serializer. Storage belongs to the caller. */
public interface IndexSink {
    <P extends PsiElement, K> void occurrence(StubIndexKey<K, P> key, K value);
}
