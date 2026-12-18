package com.intellij.psi.scope;

import com.intellij.openapi.util.Key;
import com.intellij.psi.PsiElement;
import com.intellij.psi.ResolveState;

@FunctionalInterface
public interface PsiScopeProcessor {
    boolean execute(PsiElement element, ResolveState state);
    default boolean executeForUnresolved() { return true; }
    default <T> T getHint(Key<T> key) { return null; }
    default void handleEvent(Event event, Object associated) {}

    interface Event {
        Event SET_DECLARATION_HOLDER = new Event() {};
    }
}
