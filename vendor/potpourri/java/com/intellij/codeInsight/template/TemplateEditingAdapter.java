package com.intellij.codeInsight.template;

import com.intellij.codeInsight.template.impl.TemplateState;

public abstract class TemplateEditingAdapter implements TemplateEditingListener {
    @Override public void beforeTemplateFinished(TemplateState state, Template template) {}
    @Override public void templateFinished(Template template, boolean brokenOff) {}
    @Override public void templateCancelled(Template template) {}
    @Override public void currentVariableChanged(TemplateState state, Template template, int oldIndex, int newIndex) {}
    @Override public void waitingForInput(Template template) {}
}
