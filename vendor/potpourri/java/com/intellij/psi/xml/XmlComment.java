package com.intellij.psi.xml;

import com.intellij.psi.PsiComment;

public interface XmlComment extends XmlElement, PsiComment, XmlTagChild {
    String getCommentText();
}
