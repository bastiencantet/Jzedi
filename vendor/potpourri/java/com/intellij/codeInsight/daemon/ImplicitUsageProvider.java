package com.intellij.codeInsight.daemon;

import com.intellij.openapi.extensions.ExtensionPointName;
import com.intellij.psi.PsiElement;

/** An extension may mark language-specific uses that ordinary reference analysis cannot see. */
public interface ImplicitUsageProvider {
    ExtensionPointName<ImplicitUsageProvider> EP_NAME = new ExtensionPointName<>("com.intellij.implicitUsageProvider");

    boolean isImplicitUsage(PsiElement element);
    boolean isImplicitRead(PsiElement element);
    boolean isImplicitWrite(PsiElement element);

    default boolean isImplicitlyNotNullInitialized(PsiElement element) {
        if (element == null) throw new IllegalArgumentException("Expected a PSI element");
        return false;
    }

    default boolean isClassWithCustomizedInitialization(PsiElement element) {
        if (element == null) throw new IllegalArgumentException("Expected a PSI element");
        return false;
    }
}
