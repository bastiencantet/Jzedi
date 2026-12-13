package com.intellij.execution;

import com.intellij.openapi.module.Module;
import com.intellij.openapi.project.Project;
import com.intellij.psi.PsiElement;
import java.util.Iterator;
import java.util.Objects;
import java.util.stream.Stream;

public class PsiLocation<E extends PsiElement> extends Location<E> {
    private final Project project;
    private final Module module;
    private final E element;

    public PsiLocation(E element) { this(element.getProject(), element); }

    public PsiLocation(Project project, E element) { this(project, null, element); }

    public PsiLocation(Project project, Module module, E element) {
        this.project = Objects.requireNonNull(project);
        this.element = Objects.requireNonNull(element);
        if (element.getProject() != project || (module != null && module.getProject() != project)) {
            throw new IllegalArgumentException("The PSI location belongs to a different project");
        }
        this.module = module;
    }

    @Override public E getPsiElement() { return element; }
    @Override public Project getProject() { return project; }
    @Override public Module getModule() { return module; }
    public PsiLocation<E> toPsiLocation() { return this; }

    @Override public <T extends PsiElement> Iterator<Location<T>> getAncestors(Class<T> type, boolean strict) {
        PsiElement start = strict ? element.getParent() : element;
        return Stream.iterate(start, Objects::nonNull, PsiElement::getParent)
            .filter(type::isInstance)
            .<Location<T>>map(ancestor -> new PsiLocation<>(project, module, type.cast(ancestor)))
            .iterator();
    }

    public static <T extends PsiElement> Location<T> fromPsiElement(Project project, T element) {
        return element == null ? null : new PsiLocation<>(project, element);
    }

    public static <T extends PsiElement> Location<T> fromPsiElement(T element) {
        return element == null ? null : new PsiLocation<>(element);
    }

    public static <T extends PsiElement> Location<T> fromPsiElement(T element, Module module) {
        return element == null ? null : new PsiLocation<>(element.getProject(), module, element);
    }
}
