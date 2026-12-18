package com.intellij.psi;

import com.intellij.psi.search.GlobalSearchScope;

public interface FileResolveScopeProvider {
    GlobalSearchScope getFileResolveScope();
    boolean ignoreReferencedElementAccessibility();
}
