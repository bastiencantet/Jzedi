package com.intellij.lang;

import com.intellij.ide.structureView.StructureViewBuilder;
import com.intellij.openapi.extensions.ExtensionPointName;
import com.intellij.psi.PsiFile;
import com.intellij.util.KeyedLazyInstance;

public interface PsiStructureViewFactory {
    ExtensionPointName<KeyedLazyInstance<PsiStructureViewFactory>> EP_NAME =
            ExtensionPointName.create("com.intellij.lang.psiStructureViewFactory");

    StructureViewBuilder getStructureViewBuilder(PsiFile file);
}
