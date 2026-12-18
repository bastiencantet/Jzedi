package com.intellij.codeInsight.lookup;

import com.intellij.codeInsight.completion.InsertionContext;
import com.intellij.psi.PsiElement;
import java.util.Set;

public enum AutoCompletionPolicy {
    NEVER_AUTOCOMPLETE, SETTINGS_DEPENDENT, GIVE_CHANCE_TO_OVERWRITE, ALWAYS_AUTOCOMPLETE;

    public LookupElement applyPolicy(LookupElement element) {
        if (this == element.getAutoCompletionPolicy()) return element;
        var decorated = new LookupElement() {
            @Override public String getLookupString() { return element.getLookupString(); }
            @Override public Set<String> getAllLookupStrings() { return element.getAllLookupStrings(); }
            @Override public Object getObject() { return element.getObject(); }
            @Override public PsiElement getPsiElement() { return element.getPsiElement(); }
            @Override public boolean isValid() { return element.isValid(); }
            @Override public boolean isCaseSensitive() { return element.isCaseSensitive(); }
            @Override public boolean requiresCommittedDocuments() { return element.requiresCommittedDocuments(); }
            @Override public AutoCompletionPolicy getAutoCompletionPolicy() { return AutoCompletionPolicy.this; }
            @Override public void renderElement(LookupElementPresentation presentation) { element.renderElement(presentation); }
            @Override public void handleInsert(InsertionContext context) { element.handleInsert(context); }
            @Override public <T> T as(Class<T> type) {
                T self = super.as(type);
                return self == null ? element.as(type) : self;
            }
        };
        element.copyUserDataTo(decorated);
        return decorated;
    }
}
