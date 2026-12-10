package com.intellij.psi.search.scope.packageSet;

import com.intellij.psi.PsiFile;

public interface PackageSet {
    boolean contains(PsiFile file, NamedScopesHolder holder);
}
