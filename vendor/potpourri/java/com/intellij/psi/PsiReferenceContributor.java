package com.intellij.psi;

import com.intellij.lang.Language;
import com.intellij.lang.LanguageExtension;
import java.util.List;

public abstract class PsiReferenceContributor {
    private static final LanguageExtension<PsiReferenceContributor> CONTRIBUTORS =
            new LanguageExtension<>("psi.referenceContributor") {
                @Override protected boolean includesAny() { return true; }
            };

    public abstract void registerReferenceProviders(PsiReferenceRegistrar registrar);

    public static List<PsiReferenceContributor> forLanguage(Language language) { return CONTRIBUTORS.allForLanguage(language); }
    public static void register(Language language, PsiReferenceContributor contributor) {
        CONTRIBUTORS.addExplicitExtension(language, contributor);
    }
    public static void unregister(Language language, PsiReferenceContributor contributor) {
        CONTRIBUTORS.removeExplicitExtension(language, contributor);
    }
}
