package com.intellij.execution.services;
import com.intellij.navigation.ItemPresentation;
import javax.swing.Icon;

public class SimpleServiceViewDescriptor implements ServiceViewDescriptor {
    private final ItemPresentation presentation;
    private final String id;
    public String getId() { return id; }
    public SimpleServiceViewDescriptor(String name, Icon icon) {
        this(name, icon, name);
    }
    public SimpleServiceViewDescriptor(String name, Icon icon, String id) {
        this.id = id == null ? name : id;
        presentation = new ItemPresentation() {
            public String getPresentableText() { return name; }
            public Icon getIcon(boolean unused) { return icon; }
        };
    }
    public ItemPresentation getPresentation() { return presentation; }
}
