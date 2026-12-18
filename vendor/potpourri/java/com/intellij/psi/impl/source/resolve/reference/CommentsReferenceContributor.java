package com.intellij.psi.impl.source.resolve.reference;

import com.intellij.patterns.PlatformPatterns;
import com.intellij.psi.PsiComment;
import com.intellij.psi.PsiReferenceContributor;
import com.intellij.psi.PsiReferenceRegistrar;
import com.intellij.psi.ReferenceProviderType;

public final class CommentsReferenceContributor extends PsiReferenceContributor {
    public static final ReferenceProviderType COMMENTS_REFERENCE_PROVIDER_TYPE =
            new ReferenceProviderType("commentsReferenceProvider");

    @Override public void registerReferenceProviders(PsiReferenceRegistrar registrar) {
        registrar.registerReferenceProvider(PlatformPatterns.psiElement(PsiComment.class),
                COMMENTS_REFERENCE_PROVIDER_TYPE.getProvider());
    }
}
