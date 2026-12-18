package com.intellij.codeInsight.intention.preview;

public interface IntentionPreviewInfo {
    IntentionPreviewInfo EMPTY = new IntentionPreviewInfo() {};
    IntentionPreviewInfo FALLBACK_DIFF = new IntentionPreviewInfo() {};
    IntentionPreviewInfo DIFF = new IntentionPreviewInfo() {};
    IntentionPreviewInfo DIFF_NO_TRIM = new IntentionPreviewInfo() {};
}
