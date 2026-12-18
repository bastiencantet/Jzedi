package com.intellij.lang.injection;

import com.intellij.openapi.project.PossiblyDumbAware;
import com.intellij.psi.PsiElement;
import java.util.List;

public interface MultiHostInjector extends PossiblyDumbAware {
    void getLanguagesToInject(MultiHostRegistrar registrar, PsiElement context);
    List<? extends Class<? extends PsiElement>> elementsToInjectIn();
}
