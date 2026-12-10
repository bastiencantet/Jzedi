package com.intellij.execution.ui;

import com.intellij.execution.process.ProcessOutputTypes;
import com.intellij.openapi.editor.markup.TextAttributes;
import com.intellij.openapi.util.Key;

public class ConsoleViewContentType {
    public static final ConsoleViewContentType NORMAL_OUTPUT = new ConsoleViewContentType("Normal output");
    public static final ConsoleViewContentType ERROR_OUTPUT = new ConsoleViewContentType("Error output");
    public static final ConsoleViewContentType SYSTEM_OUTPUT = new ConsoleViewContentType("System output");

    private final String name;

    private final TextAttributes attributes;

    private ConsoleViewContentType(String name) { this(name, new TextAttributes()); }

    public ConsoleViewContentType(String name, TextAttributes attributes) {
        this.name = name;
        this.attributes = attributes;
    }

    public TextAttributes getAttributes() { return attributes; }

    public String getName() { return name; }
    @Override public String toString() { return name; }

    public static ConsoleViewContentType getConsoleViewType(Key<?> key) {
        if (key == ProcessOutputTypes.STDERR) return ERROR_OUTPUT;
        if (key == ProcessOutputTypes.SYSTEM) return SYSTEM_OUTPUT;
        return NORMAL_OUTPUT;
    }
}
