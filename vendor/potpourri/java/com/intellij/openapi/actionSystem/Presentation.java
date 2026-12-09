package com.intellij.openapi.actionSystem;

public final class Presentation {
    private boolean visible = true, enabled = true;
    private String description;
    private java.util.function.Supplier<String> text = () -> null;
    private boolean popupGroup;
    public boolean isPopupGroup() { return popupGroup; }
    public void setPopupGroup(boolean value) { popupGroup = value; }
    public void copyFrom(Presentation other) {
        text = other.text;
        description = other.description;
        enabled = other.enabled;
        visible = other.visible;
        popupGroup = other.popupGroup;
        icon = other.icon;
    }
    private javax.swing.Icon icon;
    public javax.swing.Icon getIcon() { return icon; }
    public void setIcon(javax.swing.Icon value) { icon = value; }
    public void setEnabledAndVisible(boolean value) { enabled = visible = value; }
    public boolean isEnabledAndVisible() { return enabled && visible; }
    public boolean isEnabled() { return enabled; }
    public void setEnabled(boolean value) { enabled = value; }
    public boolean isVisible() { return visible; }
    public void setVisible(boolean value) { visible = value; }
    public void setText(String value) { text = () -> value; }
    public void setText(java.util.function.Supplier<String> value) { text = value; }
    public void setText(String value, boolean mayContainMnemonic) { setText(value); }
    public String getTextWithMnemonic() { return text.get(); }
    public String getText() { return text.get(); }
    public void setDescription(String value) { description = value; }
    public String getDescription() { return description; }
}
