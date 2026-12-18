package com.intellij.psi;

import com.intellij.openapi.application.ApplicationManager;
import com.intellij.psi.impl.source.resolve.reference.ReferenceProvidersRegistry;
import java.util.List;

public abstract class PsiReferenceService {
    public static class Hints {
        public static final Hints NO_HINTS = new Hints();
        public static final Hints HIGHLIGHTED_REFERENCES = new Hints();
        public final PsiElement target;
        public final Integer offsetInElement;
        public Hints() { this(null, null); }
        public Hints(PsiElement target, Integer offsetInElement) { this.target = target; this.offsetInElement = offsetInElement; }
    }

    private static final class ReferenceService extends PsiReferenceService {
        @Override public List<PsiReference> getReferences(PsiElement element, Hints hints) {
            if (!element.isValid()) return List.of();
            if (element instanceof HintedReferenceHost host) return List.of(host.getReferences(hints));
            return element instanceof ContributedReferenceHost ? List.of(ReferenceProvidersRegistry.getReferencesFromProviders(element, hints))
                    : List.of(element.getReferences());
        }
    }

    public static PsiReferenceService getService() { return ApplicationManager.getApplication().getService(ReferenceService.class); }
    public abstract List<PsiReference> getReferences(PsiElement element, Hints hints);
    public PsiReference[] getContributedReferences(PsiElement element) {
        return ReferenceProvidersRegistry.getReferencesFromProviders(element);
    }
}
