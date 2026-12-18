package com.intellij.codeInsight.lookup;

import com.intellij.codeInsight.completion.InsertionContext;
import com.intellij.openapi.util.ClassConditionKey;
import com.intellij.openapi.util.Key;
import com.intellij.openapi.util.UserDataHolderBase;
import com.intellij.psi.PsiElement;
import java.util.Set;

public abstract class LookupElement extends UserDataHolderBase {
    public static final LookupElement[] EMPTY_ARRAY = new LookupElement[0];
    public static final Key<Long> LOOKUP_ELEMENT_SHOW_TIMESTAMP_MILLIS = Key.create("lookup.element.show.timestamp");

    public abstract String getLookupString();

    public Set<String> getAllLookupStrings() { return Set.of(getLookupString()); }

    public Object getObject() { return this; }

    public PsiElement getPsiElement() { return getObject() instanceof PsiElement element ? element : null; }

    public boolean isValid() {
        var element = getPsiElement();
        return element == null || element.isValid();
    }

    public void handleInsert(InsertionContext context) {}
    public boolean requiresCommittedDocuments() { return true; }
    public AutoCompletionPolicy getAutoCompletionPolicy() { return AutoCompletionPolicy.SETTINGS_DEPENDENT; }
    public void renderElement(LookupElementPresentation presentation) { presentation.setItemText(getLookupString()); }
    public LookupElementRenderer<? extends LookupElement> getExpensiveRenderer() { return null; }
    @SuppressWarnings("unchecked")
    public <T> T as(ClassConditionKey<T> type) { return type.isInstance(this) ? (T) this : null; }
    public <T> T as(Class<T> type) { return type.isInstance(this) ? type.cast(this) : null; }
    public boolean isCaseSensitive() { return true; }

    public boolean isWorthShowingInAutoPopup() {
        return !LookupElementPresentation.renderElement(this).getTailFragments().isEmpty();
    }

    @Override public String toString() { return getLookupString(); }
}
