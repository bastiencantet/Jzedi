package com.intellij.psi;

import com.intellij.openapi.util.ClassExtension;
import com.intellij.openapi.util.TextRange;
import com.intellij.util.IncorrectOperationException;

public final class ElementManipulators extends ClassExtension<ElementManipulator> {
    public static final String EP_NAME = "com.intellij.lang.elementManipulator";
    public static final ElementManipulators INSTANCE = new ElementManipulators();
    private ElementManipulators() { super(EP_NAME); }
    @SuppressWarnings("unchecked")
    public static <T extends PsiElement> ElementManipulator<T> getManipulator(T element) {
        return INSTANCE.forClass(element.getClass());
    }
    public static <T extends PsiElement> ElementManipulator<T> getNotNullManipulator(T element) {
        var manipulator = getManipulator(element);
        if (manipulator == null) throw new IncorrectOperationException("No manipulator for " + element.getClass().getName());
        return manipulator;
    }
    public static TextRange getValueTextRange(PsiElement element) {
        var manipulator = getManipulator(element);
        return manipulator == null ? new TextRange(0, element.getTextLength()) : manipulator.getRangeInElement(element);
    }
    public static int getOffsetInElement(PsiElement element) { return getValueTextRange(element).getStartOffset(); }
    public static String getValueText(PsiElement element) { return getValueTextRange(element).substring(element.getText()); }
    public static <T extends PsiElement> T handleContentChange(T element, String content) {
        return getNotNullManipulator(element).handleContentChange(element, content);
    }
    public static <T extends PsiElement> T handleContentChange(T element, TextRange range, String content) {
        if (!element.isValid() || range.getStartOffset() < 0 || range.getEndOffset() > element.getTextLength())
            throw new IncorrectOperationException("Invalid content range");
        return getNotNullManipulator(element).handleContentChange(element, range, content);
    }
}
