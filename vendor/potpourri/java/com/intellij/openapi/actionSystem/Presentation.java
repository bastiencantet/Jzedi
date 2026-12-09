package com.intellij.openapi.actionSystem;

public final class Presentation {
    private boolean visible = true, enabled = true;
    private String text, description;
    private javax.swing.Icon icon;
    public javax.swing.Icon getIcon() { return icon; }
    public void setIcon(javax.swing.Icon value) { icon = value; }
    public void setEnabledAndVisible(boolean value) { enabled = visible = value; }
    public boolean isEnabledAndVisible() { return enabled && visible; }
    public boolean isEnabled() { return enabled; }
    public void setEnabled(boolean value) { enabled = value; }
    public boolean isVisible() { return visible; }
    public void setVisible(boolean value) { visible = value; }
    public void setText(String value) { text = value; }
    public void setText(String value, boolean mayContainMnemonic) { setText(value); }
    public String getTextWithMnemonic() { return text; }
    public String getText() { return text; }
    public void setDescription(String value) { description = value; }
    public String getDescription() { return description; }
}
