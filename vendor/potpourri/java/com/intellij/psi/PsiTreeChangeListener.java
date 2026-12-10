package com.intellij.psi;

public interface PsiTreeChangeListener extends java.util.EventListener {
    default void childAdded(PsiTreeChangeEvent event) {}
    default void childRemoved(PsiTreeChangeEvent event) {}
    default void childReplaced(PsiTreeChangeEvent event) {}
    default void childMoved(PsiTreeChangeEvent event) {}
    default void childrenChanged(PsiTreeChangeEvent event) {}
    default void propertyChanged(PsiTreeChangeEvent event) {}
}
