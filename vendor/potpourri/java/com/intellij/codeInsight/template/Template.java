package com.intellij.codeInsight.template;

import com.intellij.codeInsight.lookup.PresentableLookupValue;
import com.intellij.codeInsight.template.impl.Variable;
import java.util.List;

public abstract class Template implements PresentableLookupValue {
    public static final String END = "END";
    public static final String SELECTION = "SELECTION";

    private boolean scrollToTemplate = true;
    private boolean useStaticImport;
    public enum Property { USE_STATIC_IMPORT_IF_POSSIBLE }

    public abstract void addTextSegment(String text);
    public abstract void addVariableSegment(String name);
    public abstract List<Variable> getVariables();
    public Variable addVariable(String name, Expression expression, boolean stop) {
        return addVariable(name, expression, null, stop);
    }
    public abstract Variable addVariable(Expression expression, boolean stop);
    public abstract Variable addVariable(String name, Expression expression, Expression fallback, boolean stop);
    public abstract Variable addVariable(String name, Expression expression, Expression fallback, boolean stop, boolean skip);
    public abstract Variable addVariable(String name, String expression, String fallback, boolean stop);
    public abstract void addVariable(Variable variable);
    public abstract void addEndVariable();
    public abstract void addSelectionStartVariable();
    public abstract void addSelectionEndVariable();
    public abstract String getId();
    public abstract String getKey();
    public abstract String getDescription();
    public abstract boolean isToReformat();
    public abstract void setToReformat(boolean value);
    public abstract void setToIndent(boolean value);
    public abstract void setInline(boolean value);
    public abstract int getSegmentsCount();
    public abstract String getSegmentName(int index);
    public abstract int getSegmentOffset(int index);
    public abstract String getString();
    public abstract String getTemplateText();
    public abstract boolean isToShortenLongNames();
    public abstract void setToShortenLongNames(boolean value);

    public boolean getValue(Property property) { return switch (property) { case USE_STATIC_IMPORT_IF_POSSIBLE -> useStaticImport; }; }
    public void setValue(Property property, boolean value) {
        switch (property) { case USE_STATIC_IMPORT_IF_POSSIBLE -> useStaticImport = value; }
    }
    public static boolean getDefaultValue(Property property) {
        return switch (property) { case USE_STATIC_IMPORT_IF_POSSIBLE -> false; };
    }

    @Override public String getPresentation() {
        var description = getDescription();
        return description == null || description.isEmpty() ? getKey() : description;
    }

    public boolean isScrollToTemplate() { return scrollToTemplate; }
    public void setScrollToTemplate(boolean value) { scrollToTemplate = value; }
}
