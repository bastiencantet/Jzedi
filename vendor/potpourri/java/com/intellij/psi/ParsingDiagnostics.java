package com.intellij.psi;

import com.intellij.lang.Language;
import com.intellij.lang.PsiBuilder;
import com.intellij.openapi.application.ApplicationManager;

/** Optional parse measurements belong to the current plugin application. */
public final class ParsingDiagnostics {
    private ParsingDiagnostics() {}

    public interface ParserDiagnosticsHandler {
        void registerParse(PsiBuilder builder, Language language, long startTime);
    }

    public static void registerParse(PsiBuilder builder, Language language, long startTime) {
        if (builder == null || language == null)
            throw new IllegalArgumentException("Expected a builder and a language");
        var handler = ApplicationManager.getApplication().getService(ParserDiagnosticsHandler.class);
        if (handler != null) handler.registerParse(builder, language, startTime);
    }
}
