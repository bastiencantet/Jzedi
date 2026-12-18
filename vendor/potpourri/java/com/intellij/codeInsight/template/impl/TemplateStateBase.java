package com.intellij.codeInsight.template.impl;

import com.intellij.codeInsight.template.TextResult;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.editor.Editor;
import java.util.HashMap;
import java.util.Map;

public class TemplateStateBase {
    private final Editor editor;
    private Document document;
    private final Map<Object, Object> properties = new HashMap<>();

    public TemplateStateBase(Editor editor, Document document) { this.editor = editor; this.document = document; }

    public Editor getEditor() { return editor; }
    protected Document getDocument() { return document; }
    protected void setDocument(Document document) { this.document = document; }
    public Map<Object, Object> getProperties() { return properties; }
    public TextResult getVariableValue(String name) { return null; }
    public boolean isDisposed() { return document == null; }
    protected TemplateBase getTemplate() { return null; }
}
