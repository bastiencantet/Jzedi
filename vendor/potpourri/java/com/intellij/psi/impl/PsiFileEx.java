package com.intellij.psi.impl;

import com.intellij.openapi.extensions.ExtensionPointName;
import com.intellij.openapi.util.Key;
import com.intellij.psi.PsiFile;

public interface PsiFileEx extends PsiFile {
    Key<Boolean> BATCH_REFERENCE_PROCESSING = Key.create("BATCH_REFERENCE_PROCESSING");

    boolean isContentsLoaded();
    void onContentReload();
    void markInvalidated();

    static boolean isBatchReferenceProcessingEnabled(PsiFile file) {
        if (file == null) throw new IllegalArgumentException("Expected a PSI file");
        return Boolean.TRUE.equals(file.getUserData(BATCH_REFERENCE_PROCESSING))
                && BatchReferenceProcessingSuppressor.EP_NAME.findFirstSafe(suppressor -> suppressor.isSuppressed(file)) == null;
    }

    interface BatchReferenceProcessingSuppressor {
        ExtensionPointName<BatchReferenceProcessingSuppressor> EP_NAME =
                ExtensionPointName.create("com.intellij.psi.batchReferenceProcessingSuppressor");

        boolean isSuppressed(PsiFile file);
    }
}
