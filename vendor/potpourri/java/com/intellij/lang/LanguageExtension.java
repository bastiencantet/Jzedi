package com.intellij.lang;

import com.intellij.openapi.application.ApplicationManager;
import potpourri.WindowPool;

/** Resolves language extensions in the calling worker with exact-language precedence. */
public class LanguageExtension<T> {
    private final String prefix;
    private final Class<T> contract;

    protected LanguageExtension(String point, Class<T> contract) {
        prefix = "@" + point + ":";
        this.contract = contract;
    }

    protected final String declaredImplementation(Language language) {
        var application = (ApplicationManager) ApplicationManager.getApplication();
        for (var candidate = language; candidate != null; candidate = candidate.getBaseLanguage()) {
            String id = candidate.getID();
            if (id.isEmpty() || id.indexOf(':') >= 0) continue;
            var declared = application.declaredImplementations(prefix + id + ":");
            if (declared.size() > 1) throw new IllegalStateException("Conflicting " + prefix + " declarations for " + id);
            if (!declared.isEmpty()) return declared.get(0);
        }
        return null;
    }

    public T forLanguage(Language language) {
        String implementation = declaredImplementation(language);
        if (implementation == null) return null;
        try {
            var type = Class.forName(implementation, false, WindowPool.pluginCallerLoader()).asSubclass(contract);
            return ApplicationManager.getApplication().getService(type);
        } catch (ClassNotFoundException | ClassCastException failure) {
            throw new IllegalStateException("Cannot resolve language extension " + implementation, failure);
        }
    }
}
