package com.intellij.openapi.actionSystem;

import com.intellij.psi.PsiDocumentManager;

public interface PerformWithDocumentsCommitted {
    default boolean isPerformWithDocumentsCommitted() { return true; }

    static boolean isPerformWithDocumentsCommitted(AnAction action) {
        return action instanceof PerformWithDocumentsCommitted contract && contract.isPerformWithDocumentsCommitted();
    }

    static void commitDocumentsIfNeeded(AnAction action, AnActionEvent event) {
        var project = event.getProject();
        if (project != null && !project.isDisposed() && isPerformWithDocumentsCommitted(action))
            PsiDocumentManager.getInstance(project).commitAllDocuments();
    }
}
