package com.intellij.codeInsight.daemon;

import com.intellij.codeInsight.intention.IntentionAction;
import com.intellij.openapi.util.TextRange;

public interface QuickFixActionRegistrar {
    void register(IntentionAction fix);
    void register(TextRange range, IntentionAction fix, HighlightDisplayKey key);
}
