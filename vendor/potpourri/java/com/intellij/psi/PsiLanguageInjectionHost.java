package com.intellij.psi;

import com.intellij.model.psi.PsiExternalReferenceHost;

public interface PsiLanguageInjectionHost extends PsiExternalReferenceHost {
    boolean isValidHost();
    PsiLanguageInjectionHost updateText(String text);
    LiteralTextEscaper<? extends PsiLanguageInjectionHost> createLiteralTextEscaper();
}
