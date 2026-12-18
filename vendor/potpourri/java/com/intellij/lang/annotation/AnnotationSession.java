package com.intellij.lang.annotation;

import com.intellij.openapi.util.Key;
import com.intellij.openapi.util.TextRange;
import com.intellij.openapi.util.UserDataHolder;
import com.intellij.openapi.util.UserDataHolderBase;
import com.intellij.psi.PsiFile;
import java.util.Objects;

public class AnnotationSession implements UserDataHolder {
    private final PsiFile file;
    private final UserDataHolderBase data = new UserDataHolderBase();

    public AnnotationSession(PsiFile file) { this.file = Objects.requireNonNull(file); }
    public PsiFile getFile() { return file; }
    public TextRange getPriorityRange() { return file.getTextRange(); }
    public TextRange getHighlightRange() { return file.getTextRange(); }
    @Override public <T> T getUserData(Key<T> key) { return data.getUserData(key); }
    @Override public <T> void putUserData(Key<T> key, T value) { data.putUserData(key, value); }
    public HighlightSeverity getMinimumSeverity() { return null; }
}
