package com.intellij.codeInsight.intention;

public interface CommonIntentionAction {
    CommonIntentionAction[] EMPTY_ARRAY = new CommonIntentionAction[0];

    String getFamilyName();
    IntentionAction asIntention();
}
