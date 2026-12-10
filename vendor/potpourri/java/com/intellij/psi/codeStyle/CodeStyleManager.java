package com.intellij.psi.codeStyle;

import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.TextRange;
import com.intellij.psi.*;
import java.util.Objects;

/** Plain text has no indentation rules. Keep whitespace supplied by the editor action. */
public abstract class CodeStyleManager {
    public static CodeStyleManager getInstance(Project project) {
        var manager = PsiDocumentManager.getInstance(project);
        return new CodeStyleManager() {
            @Override public void adjustLineIndent(PsiFile file, TextRange range) {
                if (!file.isValid() || manager.getDocument(file) == null)
                    throw new IllegalArgumentException("Expected a current PSI file");
                Objects.checkFromToIndex(range.getStartOffset(), range.getEndOffset(), file.getTextLength());
                if (file.getChildren().length != 0)
                    throw new UnsupportedOperationException("Language-specific formatting is unavailable");
            }
        };
    }

    public abstract void adjustLineIndent(PsiFile file, TextRange range);
}
