package com.intellij.psi;

public final class SmartPointersKt {
    private SmartPointersKt() {}
    public static <E extends PsiElement> SmartPsiElementPointer<E> createSmartPointer(E element) {
        return SmartPointerManager.createPointer(element);
    }
}
