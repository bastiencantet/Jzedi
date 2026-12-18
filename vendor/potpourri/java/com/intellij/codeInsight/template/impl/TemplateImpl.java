package com.intellij.codeInsight.template.impl;

import com.intellij.codeInsight.template.Expression;
import com.intellij.openapi.options.SchemeElement;
import java.util.ArrayList;
import java.util.Objects;
import java.util.Set;

public class TemplateImpl extends TemplateBase implements SchemeElement {
    public static final String ARG = "ARG";
    private static final String SELECTION_START = "SELECTION_START";
    private static final String SELECTION_END = "SELECTION_END";
    public static final Set<String> INTERNAL_VARS_SET = Set.of(END, SELECTION, SELECTION_START, SELECTION_END, ARG);

    private String key;
    private String groupName;
    private String description;
    private String id;
    private char shortcutChar = TemplateSettings.DEFAULT_CHAR;
    private boolean inline;
    private boolean reformat;
    private boolean indent = true;
    private boolean shortenLongNames = true;
    private boolean deactivated;
    private final ArrayList<Variable> variables = new ArrayList<>();

    private boolean programmatic;

    public TemplateImpl(String key, String group) {
        this(key, "", group);
        programmatic = true;
    }
    public TemplateImpl(String key, String text, String group) { this(key, text, group, true); }
    public TemplateImpl(String key, String text, String group, boolean storeBuildingStacktrace) {
        this.key = Objects.requireNonNull(key);
        groupName = Objects.requireNonNull(group);
        setString(Objects.toString(text, ""));
    }

    @Override public Variable addVariable(Expression expression, boolean stop) {
        var name = "VAR" + variables.size();
        return addVariable(name, expression, stop);
    }
    @Override public Variable addVariable(String name, Expression expression, Expression fallback, boolean stop) {
        return addVariable(name, expression, fallback, stop, false);
    }
    @Override public Variable addVariable(String name, Expression expression, Expression fallback, boolean stop, boolean skip) {
        if (programmatic) addVariableSegment(name);
        var result = new Variable(name, expression, fallback, stop, skip);
        addVariable(result);
        return result;
    }
    @Override public Variable addVariable(String name, String expression, String fallback, boolean stop) {
        if (programmatic) addVariableSegment(name);
        var result = new Variable(name, expression, fallback, stop);
        addVariable(result);
        return result;
    }
    @Override public void addVariable(Variable variable) { variables.add(Objects.requireNonNull(variable)); }
    @Override public void addEndVariable() { addVariableSegment(END); }
    @Override public void addSelectionStartVariable() { addVariableSegment(SELECTION_START); }
    @Override public void addSelectionEndVariable() { addVariableSegment(SELECTION_END); }
    @Override public String getId() { return id; }
    public void setId(String value) { id = value; }
    @Override public String getKey() { return key; }
    public void setKey(String value) { key = Objects.requireNonNull(value); }
    @Override public String getDescription() { return description; }
    public void setDescription(String value) { description = value; }
    public String getGroupName() { return groupName; }
    @Override public void setGroupName(String value) { groupName = Objects.requireNonNull(value); }
    public char getShortcutChar() { return shortcutChar; }
    public void setShortcutChar(char value) { shortcutChar = value; }
    public boolean isInline() { return inline; }
    @Override public void setInline(boolean value) { inline = value; }
    @Override public boolean isToReformat() { return reformat; }
    @Override public void setToReformat(boolean value) { reformat = value; }
    @Override public void setToIndent(boolean value) { indent = value; }
    public boolean isToIndent() { return indent; }
    @Override public boolean isToShortenLongNames() { return shortenLongNames; }
    @Override public void setToShortenLongNames(boolean value) { shortenLongNames = value; }
    public boolean isDeactivated() { return deactivated; }
    public void setDeactivated(boolean value) { deactivated = value; }
    public boolean hasArgument() {
        for (int i = 0; i < getSegmentsCount(); i++) if (ARG.equals(getSegmentName(i))) return true;
        return false;
    }

    public int getEndSegmentNumber() {
        for (int i = 0; i < getSegmentsCount(); i++) if (END.equals(getSegmentName(i))) return i;
        return -1;
    }

    @Override public ArrayList<Variable> getVariables() { return variables; }
    public int getVariableCount() { return variables.size(); }
    public String getVariableNameAt(int index) { return variables.get(index).getName(); }
    public String getExpressionStringAt(int index) { return variables.get(index).getExpressionString(); }
    public String getDefaultValueStringAt(int index) { return variables.get(index).getDefaultValueString(); }
    public Expression getDefaultValueAt(int index) { return variables.get(index).getDefaultValueExpression(); }
    public boolean isAlwaysStopAt(int index) { return variables.get(index).isAlwaysStopAt(); }
    public void removeVariable(int index) { variables.remove(index); }

    @Override public TemplateImpl copy() {
        var result = new TemplateImpl(key, groupName);
        result.resetFrom(this);
        return result;
    }

    public void resetFrom(TemplateImpl source) {
        if (this == source) return;
        setString(source.getString());
        key = source.key;
        programmatic = source.programmatic;
        description = source.description;
        id = source.id;
        shortcutChar = source.shortcutChar;
        inline = source.inline;
        reformat = source.reformat;
        indent = source.indent;
        shortenLongNames = source.shortenLongNames;
        deactivated = source.deactivated;
        setScrollToTemplate(source.isScrollToTemplate());
        var property = Property.USE_STATIC_IMPORT_IF_POSSIBLE;
        setValue(property, source.getValue(property));
        variables.clear();
        source.variables.stream().map(Variable::new).forEach(variables::add);
    }
}
