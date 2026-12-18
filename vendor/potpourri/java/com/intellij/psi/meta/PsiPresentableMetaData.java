package com.intellij.psi.meta;

import javax.swing.Icon;

public interface PsiPresentableMetaData extends PsiMetaData {
    String getTypeName();
    Icon getIcon();
}
