package com.intellij.codeInsight.template;

import com.intellij.codeInsight.template.impl.TemplateState;
import java.util.EventListener;

@FunctionalInterface
public interface TemplateManagerListener extends EventListener {
    void templateStarted(TemplateState state);
}
