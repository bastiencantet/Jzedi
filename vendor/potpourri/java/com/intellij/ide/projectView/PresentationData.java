package com.intellij.ide.projectView;

import com.intellij.navigation.ItemPresentation;
import com.intellij.openapi.editor.colors.TextAttributesKey;
import com.intellij.ui.SimpleTextAttributes;
import javax.swing.Icon;

public class PresentationData implements ItemPresentation {
    private String text, tooltip, location;
    private Icon icon;
    private TextAttributesKey attributesKey;
    private final StringBuilder fragments = new StringBuilder();

    public PresentationData() {}
    public PresentationData(String text, String location, Icon icon, TextAttributesKey attributesKey) {
        this.text = text;
        this.location = location;
        this.icon = icon;
        this.attributesKey = attributesKey;
    }

    public void addText(String fragment, SimpleTextAttributes attributes) { fragments.append(fragment); }
    public void clearText() { fragments.setLength(0); }
    public String getDisplayText() { return fragments.isEmpty() ? text : fragments.toString(); }
    public TextAttributesKey getTextAttributesKey() { return attributesKey; }
    public void setAttributesKey(TextAttributesKey attributesKey) { this.attributesKey = attributesKey; }

    public void setIcon(Icon icon) { this.icon = icon; }
    public Icon getIcon(boolean unused) { return icon; }
    public void setPresentableText(String text) { this.text = text; }
    public String getPresentableText() { return text; }
    public void setTooltip(String tooltip) { this.tooltip = tooltip; }
    public String getTooltip() { return tooltip; }
    public void setLocationString(String location) { this.location = location; }
    public String getLocationString() { return location; }
}
