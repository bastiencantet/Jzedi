package com.intellij.psi;

public interface PsiPolyVariantReference extends PsiReference {
    ResolveResult[] multiResolve(boolean incompleteCode);
}
