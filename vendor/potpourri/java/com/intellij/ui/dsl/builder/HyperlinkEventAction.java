package com.intellij.ui.dsl.builder;

import javax.swing.event.HyperlinkEvent;

@FunctionalInterface
public interface HyperlinkEventAction {
    void hyperlinkActivated(HyperlinkEvent event);
}
