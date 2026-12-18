package com.intellij.util.indexing;

import com.intellij.psi.PsiFile;

public interface FileContent extends IndexedFile {
    byte[] getContent();
    CharSequence getContentAsText();
    PsiFile getPsiFile();
}
