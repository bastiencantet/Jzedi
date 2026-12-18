package com.intellij.codeInsight.template;

import com.intellij.codeInsight.template.impl.TemplateState;

public interface TemplateEditingListener {
    void beforeTemplateFinished(TemplateState state, Template template);
    default void beforeTemplateFinished(TemplateState state, Template template, boolean brokenOff) {
        beforeTemplateFinished(state, template);
    }
    void templateFinished(Template template, boolean brokenOff);
    void templateCancelled(Template template);
    void currentVariableChanged(TemplateState state, Template template, int oldIndex, int newIndex);
    void waitingForInput(Template template);
}
