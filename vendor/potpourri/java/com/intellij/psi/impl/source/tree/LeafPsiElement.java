package com.intellij.psi.impl.source.tree;

import com.intellij.lang.Language;
import com.intellij.openapi.project.Project;
import com.intellij.psi.tree.IElementType;
import java.util.Objects;
import potpourri.Element;

public class LeafPsiElement extends Element {
    private final String detachedText;

    protected LeafPsiElement(Element parent, IElementType type, int start, int end) {
        super(parent, type, start, end);
        detachedText = null;
    }

    public LeafPsiElement(IElementType type, CharSequence text) {
        this(Objects.requireNonNull(type), Objects.requireNonNull(text).toString());
    }

    private LeafPsiElement(IElementType type, String text) {
        super(null, type, 0, text.length());
        detachedText = text;
    }

    @Override public String getText() {
        return detachedText == null ? super.getText() : detachedText;
    }

    @Override public Language getLanguage() {
        return detachedText == null ? super.getLanguage() : getElementType().getLanguage();
    }

    @Override public Project getProject() {
        if (detachedText != null) throw new IllegalStateException("Detached leaf has no project");
        return super.getProject();
    }

    @Override public boolean isValid() {
        return detachedText == null && super.isValid();
    }
}
