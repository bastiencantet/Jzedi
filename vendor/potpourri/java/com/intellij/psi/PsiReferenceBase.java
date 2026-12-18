package com.intellij.psi;

import com.intellij.openapi.util.TextRange;
import java.util.Objects;

public abstract class PsiReferenceBase<T extends PsiElement> implements PsiReference {
    protected final T myElement;
    protected boolean mySoft;
    private TextRange range;

    public PsiReferenceBase(T element, TextRange range, boolean soft) {
        myElement = Objects.requireNonNull(element);
        this.range = range;
        mySoft = soft;
    }
    public PsiReferenceBase(T element, TextRange range) { this(element, range, false); }
    public PsiReferenceBase(T element, boolean soft) { this(element, null, soft); }
    public PsiReferenceBase(T element) { this(element, false); }

    @Override public T getElement() { return myElement; }
    @Override public TextRange getRangeInElement() {
        if (range == null) range = calculateDefaultRangeInElement();
        return range;
    }
    public void setRangeInElement(TextRange value) { range = Objects.requireNonNull(value); }
    protected TextRange calculateDefaultRangeInElement() { return TextRange.from(0, myElement.getTextLength()); }
    public String getValue() { return getRangeInElement().substring(myElement.getText()); }
    @Override public String getCanonicalText() { return getValue(); }
    @Override public boolean isSoft() { return mySoft; }

    @Override public PsiElement handleElementRename(String newName) {
        if (myElement instanceof PsiNamedElement named && getRangeInElement().equalsToRange(0, myElement.getTextLength()))
            return named.setName(newName);
        return PsiReference.super.handleElementRename(newName);
    }

    public static <T extends PsiElement> PsiReferenceBase<T> createSelfReference(T element, PsiElement resolved) {
        return new Immediate<>(element, true, resolved);
    }
    public static <T extends PsiElement> PsiReferenceBase<T> createSelfReference(T element, TextRange range, PsiElement resolved) {
        return new Immediate<>(element, range, true, resolved);
    }

    public static class Immediate<T extends PsiElement> extends PsiReferenceBase<T> {
        private final PsiElement target;
        public Immediate(T element, boolean soft, PsiElement target) { this(element, null, soft, target); }
        public Immediate(T element, TextRange range, PsiElement target) { this(element, range, false, target); }
        public Immediate(T element, TextRange range, boolean soft, PsiElement target) {
            super(element, range, soft);
            this.target = target;
        }
        @Override public PsiElement resolve() { return target != null && target.isValid() ? target : null; }
    }
}
