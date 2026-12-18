package com.intellij.psi.xml;

import com.intellij.model.psi.PsiExternalReferenceHost;

public interface XmlNamedReferenceHost extends PsiExternalReferenceHost {
    String getHostName();
}
