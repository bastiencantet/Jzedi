package com.intellij.openapi.application;

import com.intellij.openapi.project.Project;
import com.intellij.psi.PsiDocumentManager;

public interface ReadConstraint {
    Companion Companion = new Companion();
    void prepare();

    final class Companion {
        public ReadConstraint withDocumentsCommitted(Project project) {
            return () -> {
                if (project.isDisposed()) throw new com.intellij.openapi.progress.ProcessCanceledException();
                PsiDocumentManager.commitIfAttached(project);
            };
        }
    }
}
