package com.intellij.ide.projectView;

import com.intellij.navigation.ItemPresentation;
import javax.swing.Icon;

public class PresentationData implements ItemPresentation {
    private String text, tooltip, location;
    private Icon icon;
    public void setIcon(Icon icon) { this.icon = icon; }
    public Icon getIcon(boolean unused) { return icon; }
    public void setPresentableText(String text) { this.text = text; }
    public String getPresentableText() { return text; }
    public void setTooltip(String tooltip) { this.tooltip = tooltip; }
    public String getTooltip() { return tooltip; }
    public void setLocationString(String location) { this.location = location; }
    public String getLocationString() { return location; }
}
