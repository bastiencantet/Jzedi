package com.intellij.codeInsight.lookup;

public abstract class LookupElementRenderer<T extends LookupElement> {
    public abstract void renderElement(T element, LookupElementPresentation presentation);
}
