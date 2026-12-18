package com.intellij.psi.codeStyle;

import java.util.List;
import java.util.Objects;
import org.jdom.Element;

public abstract class CustomCodeStyleSettings implements Cloneable {
    private final String tagName;
    private CodeStyleSettings container;

    protected CustomCodeStyleSettings(String tagName, CodeStyleSettings container) {
        this.tagName = Objects.requireNonNull(tagName);
        this.container = Objects.requireNonNull(container);
    }

    public final CodeStyleSettings getContainer() { return container; }
    public final String getTagName() { return tagName; }
    public List<String> getKnownTagNames() { return List.of(tagName); }

    public void readExternal(Element element) throws com.intellij.openapi.util.InvalidDataException {
        var child = element.getChild(tagName);
        if (child != null) CodeStyleFields.read(child, this);
    }

    public void writeExternal(Element element, CustomCodeStyleSettings defaults)
            throws com.intellij.openapi.util.WriteExternalException {
        var child = new Element(tagName);
        CodeStyleFields.write(child, this, defaults);
        if (!child.getChildren().isEmpty()) element.addContent(child);
    }

    @Override public Object clone() {
        try { return super.clone(); }
        catch (CloneNotSupportedException impossible) { throw new AssertionError(impossible); }
    }

    final CustomCodeStyleSettings copyFor(CodeStyleSettings settings) {
        var copy = (CustomCodeStyleSettings) clone();
        copy.container = settings;
        return copy;
    }

    @Override public boolean equals(Object other) {
        return this == other || other instanceof CustomCodeStyleSettings settings && CodeStyleFields.equal(this, settings);
    }
    @Override public int hashCode() { return CodeStyleFields.hash(this); }
}
