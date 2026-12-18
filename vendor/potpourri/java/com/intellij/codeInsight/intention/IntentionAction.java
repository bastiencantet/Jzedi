package com.intellij.codeInsight.intention;

import com.intellij.codeInsight.intention.preview.IntentionPreviewInfo;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.project.PossiblyDumbAware;
import com.intellij.openapi.project.Project;
import com.intellij.psi.PsiFile;
import com.intellij.util.IncorrectOperationException;

public interface IntentionAction extends FileModifier, CommonIntentionAction, PossiblyDumbAware {
    IntentionAction[] EMPTY_ARRAY = new IntentionAction[0];

    String getText();
    boolean isAvailable(Project project, Editor editor, PsiFile file);
    void invoke(Project project, Editor editor, PsiFile file) throws IncorrectOperationException;
    @Override boolean startInWriteAction();
    @Override default IntentionAction asIntention() { return this; }
    default IntentionPreviewInfo generatePreview(Project project, Editor editor, PsiFile file) {
        return IntentionPreviewInfo.EMPTY;
    }
}
