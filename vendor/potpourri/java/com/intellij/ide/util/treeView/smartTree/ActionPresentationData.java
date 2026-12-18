package com.intellij.ide.util.treeView.smartTree;

import javax.swing.Icon;

public class ActionPresentationData implements ActionPresentation {
    private final String text;
    private final String description;
    private final Icon icon;

    public ActionPresentationData(String text, String description, Icon icon) {
        this.text = text;
        this.description = description;
        this.icon = icon;
    }

    @Override public String getText() { return text; }
    @Override public String getDescription() { return description; }
    @Override public Icon getIcon() { return icon; }
}
