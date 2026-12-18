package com.intellij.codeInsight.lookup;

import java.awt.Component;
import java.awt.event.InputEvent;

public interface LookupEx extends Lookup {
    boolean performGuardedChange(Runnable change);
    void setCurrentItem(LookupElement item);
    Component getComponent();
    void showElementActions(InputEvent input);
    void hideLookup(boolean explicitly);
    LookupPresentation getPresentation();
    void setPresentation(LookupPresentation presentation);
}
