package com.intellij.psi;

public interface PsiTreeChangeListener extends java.util.EventListener {
    default void beforeChildAddition(PsiTreeChangeEvent event) {}
    default void beforeChildRemoval(PsiTreeChangeEvent event) {}
    default void beforeChildReplacement(PsiTreeChangeEvent event) {}
    default void beforeChildMovement(PsiTreeChangeEvent event) {}
    default void beforeChildrenChange(PsiTreeChangeEvent event) {}
    default void beforePropertyChange(PsiTreeChangeEvent event) {}
    default void childAdded(PsiTreeChangeEvent event) {}
    default void childRemoved(PsiTreeChangeEvent event) {}
    default void childReplaced(PsiTreeChangeEvent event) {}
    default void childMoved(PsiTreeChangeEvent event) {}
    default void childrenChanged(PsiTreeChangeEvent event) {}
    default void propertyChanged(PsiTreeChangeEvent event) {}
}
