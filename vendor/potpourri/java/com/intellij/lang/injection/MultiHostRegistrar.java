package com.intellij.lang.injection;

import com.intellij.lang.Language;
import com.intellij.openapi.util.Key;
import com.intellij.openapi.util.TextRange;
import com.intellij.psi.PsiLanguageInjectionHost;

public interface MultiHostRegistrar {
    MultiHostRegistrar startInjecting(Language language);
    default MultiHostRegistrar startInjecting(Language language, String extension) { return startInjecting(language); }
    MultiHostRegistrar addPlace(String prefix, String suffix, PsiLanguageInjectionHost host, TextRange range);
    default MultiHostRegistrar makeInspectionsLenient(boolean value) {
        return putInjectedFileUserData(InjectedLanguageManager.LENIENT_INSPECTIONS, value);
    }
    default MultiHostRegistrar frankensteinInjection(boolean value) {
        return putInjectedFileUserData(InjectedLanguageManager.FRANKENSTEIN_INJECTION, value);
    }
    default <T> MultiHostRegistrar putInjectedFileUserData(Key<T> key, T value) {
        throw new UnsupportedOperationException("The registrar does not accept file metadata");
    }
    void doneInjecting();
}
