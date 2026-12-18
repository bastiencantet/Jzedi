package com.intellij.psi.search;

import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiReference;
import com.intellij.util.Processor;
import java.util.Arrays;

public abstract class RequestResultProcessor {
    private final Object[] identity;
    protected RequestResultProcessor(Object... identity) { this.identity = identity.clone(); }
    @Override public boolean equals(Object obj) {
        return obj != null && obj.getClass() == getClass() && Arrays.equals(identity, ((RequestResultProcessor) obj).identity);
    }
    @Override public int hashCode() { return Arrays.hashCode(identity); }
    public abstract boolean processTextOccurrence(PsiElement element, int offset, Processor<? super PsiReference> processor);
}
