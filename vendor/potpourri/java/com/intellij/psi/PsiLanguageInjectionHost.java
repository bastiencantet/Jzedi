package com.intellij.psi;

import com.intellij.model.psi.PsiExternalReferenceHost;
import com.intellij.openapi.util.Segment;
import com.intellij.openapi.util.TextRange;
import java.util.List;

public interface PsiLanguageInjectionHost extends PsiExternalReferenceHost {
    boolean isValidHost();
    PsiLanguageInjectionHost updateText(String text);
    LiteralTextEscaper<? extends PsiLanguageInjectionHost> createLiteralTextEscaper();

    @FunctionalInterface
    interface InjectedPsiVisitor {
        void visit(PsiFile file, List<? extends Shred> places);
    }

    interface Shred {
        Segment getHostRangeMarker();
        TextRange getRangeInsideHost();
        boolean isValid();
        void dispose();
        PsiLanguageInjectionHost getHost();
        TextRange getRange();
        String getPrefix();
        String getSuffix();
    }
}
