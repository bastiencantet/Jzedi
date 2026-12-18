package com.intellij.psi;

import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.psi.impl.source.resolve.reference.ArbitraryPlaceUrlReferenceProvider;
import com.intellij.util.ProcessingContext;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import potpourri.WindowPool;

/** A provider key can be shared across different language contributors in one plugin worker. */
public final class ReferenceProviderType {
    public static final String EP_NAME = "com.intellij.referenceProviderType";
    private final String id;

    public ReferenceProviderType(String id) { this.id = Objects.requireNonNull(id); }
    @Override public String toString() { return id; }

    private List<PsiReferenceProvider> providers() {
        var application = (ApplicationManager) ApplicationManager.getApplication();
        var loader = WindowPool.pluginCallerLoader();
        var providers = new ArrayList<PsiReferenceProvider>();
        if ("commentsReferenceProvider".equals(id))
            providers.add(application.getService(ArbitraryPlaceUrlReferenceProvider.class));
        if (id.isEmpty() || id.indexOf(':') >= 0) return providers;
        for (var implementation : application.declaredImplementations("@" + EP_NAME + ":" + id + ":")) {
            try {
                var type = Class.forName(implementation, false, loader).asSubclass(PsiReferenceProvider.class);
                var provider = application.getService(type);
                if (!providers.contains(provider)) providers.add(provider);
            } catch (ClassNotFoundException | ClassCastException failure) {
                throw new IllegalStateException("Invalid reference provider for " + id, failure);
            }
        }
        return providers;
    }

    public PsiReferenceProvider getProvider() {
        return new PsiReferenceProvider() {
            @Override public PsiReference[] getReferencesByElement(PsiElement element, ProcessingContext context) {
                if (!element.isValid()) return PsiReference.EMPTY_ARRAY;
                var result = new ArrayList<PsiReference>();
                for (var provider : providers()) {
                    ProgressManager.checkCanceled();
                    for (var reference : provider.getReferencesByElement(element, context)) {
                        if (reference != null && reference.getElement() == element) result.add(reference);
                    }
                }
                return result.isEmpty() ? PsiReference.EMPTY_ARRAY : result.toArray(PsiReference.EMPTY_ARRAY);
            }

            @Override public boolean acceptsTarget(PsiElement target) {
                return providers().stream().anyMatch(provider -> provider.acceptsTarget(target));
            }
            @Override public boolean acceptsHints(PsiElement element, PsiReferenceService.Hints hints) {
                return providers().stream().anyMatch(provider -> provider.acceptsHints(element, hints));
            }
        };
    }
}
