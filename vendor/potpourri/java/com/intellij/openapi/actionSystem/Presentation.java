package com.intellij.openapi.actionSystem;

import com.intellij.openapi.util.Key;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Supplier;

public final class Presentation implements Cloneable {
    public static final Supplier<String> NULL_STRING = () -> null;

    private boolean visible = true, enabled = true;
    private boolean preferInjectedPsi;
    private boolean applicationScope;
    private boolean disableGroupIfEmpty;

    public Presentation() {}
    public Presentation(String text) { setText(text); }
    public Presentation(Supplier<String> text) { setText(text); }
    private Supplier<String> description = NULL_STRING;
    private Supplier<String> text = NULL_STRING;
    private Map<String, Object> clientProperties;
    private boolean popupGroup;
    private boolean performGroup, hideGroupIfEmpty;
    public boolean isPopupGroup() { return popupGroup; }
    public void setPopupGroup(boolean value) { popupGroup = value; }
    public boolean isPerformGroup() { return performGroup; }
    public void setPerformGroup(boolean value) { performGroup = value; }
    public boolean isDisableGroupIfEmpty() { return disableGroupIfEmpty; }
    public void setDisableGroupIfEmpty(boolean value) { disableGroupIfEmpty = value; }
    public boolean isPreferInjectedPsi() { return preferInjectedPsi; }
    public void setPreferInjectedPsi(boolean value) { preferInjectedPsi = value; }
    public boolean isApplicationScope() { return applicationScope; }
    public void setApplicationScope(boolean value) { applicationScope = value; }
    public boolean isHideGroupIfEmpty() { return hideGroupIfEmpty; }
    public void setHideGroupIfEmpty(boolean value) { hideGroupIfEmpty = value; }
    @Override public Presentation clone() {
        var copy = new Presentation();
        copy.copyFrom(this);
        return copy;
    }

    public void copyFrom(Presentation other) {
        text = other.text;
        description = other.description;
        enabled = other.enabled;
        visible = other.visible;
        popupGroup = other.popupGroup;
        performGroup = other.performGroup;
        hideGroupIfEmpty = other.hideGroupIfEmpty;
        icon = other.icon;
        disabledIcon = other.disabledIcon;
        selectedIcon = other.selectedIcon;
        hoveredIcon = other.hoveredIcon;
        preferInjectedPsi = other.preferInjectedPsi;
        applicationScope = other.applicationScope;
        disableGroupIfEmpty = other.disableGroupIfEmpty;
        clientProperties = other.clientProperties == null ? null : new HashMap<>(other.clientProperties);
    }

    @SuppressWarnings("unchecked")
    public <T> T getClientProperty(Key<T> key) {
        return (T) getClientProperty(key.toString());
    }

    public <T> void putClientProperty(Key<T> key, T value) {
        putClientProperty(key.toString(), value);
    }

    @Deprecated
    public Object getClientProperty(String key) {
        return clientProperties == null ? null : clientProperties.get(key);
    }

    @Deprecated
    public void putClientProperty(String key, Object value) {
        if (value == null) {
            if (clientProperties != null) clientProperties.remove(key);
            return;
        }
        if (clientProperties == null) clientProperties = new HashMap<>();
        clientProperties.put(key, value);
    }
    private Supplier<? extends javax.swing.Icon> icon;
    private javax.swing.Icon disabledIcon, hoveredIcon, selectedIcon;
    public javax.swing.Icon getIcon() { return icon == null ? null : icon.get(); }
    public void setIcon(javax.swing.Icon value) { setIconSupplier(value == null ? null : () -> value); }
    public Supplier<? extends javax.swing.Icon> getIconSupplier() { return icon; }
    public void setIconSupplier(Supplier<? extends javax.swing.Icon> value) { icon = value; }
    public javax.swing.Icon getDisabledIcon() { return disabledIcon; }
    public void setDisabledIcon(javax.swing.Icon value) { disabledIcon = value; }
    public javax.swing.Icon getHoveredIcon() { return hoveredIcon; }
    public void setHoveredIcon(javax.swing.Icon value) { hoveredIcon = value; }
    public javax.swing.Icon getSelectedIcon() { return selectedIcon; }
    public void setSelectedIcon(javax.swing.Icon value) { selectedIcon = value; }
    public void setEnabledAndVisible(boolean value) { enabled = visible = value; }
    public boolean isEnabledAndVisible() { return enabled && visible; }
    public boolean isEnabled() { return enabled; }
    public void setEnabled(boolean value) { enabled = value; }
    public boolean isVisible() { return visible; }
    public void setVisible(boolean value) { visible = value; }
    public void setText(String value) { text = () -> value; }
    public void setText(Supplier<String> value) { text = value == null ? NULL_STRING : value; }
    public void setText(String value, boolean mayContainMnemonic) { setText(value); }
    public String getTextWithMnemonic() { return text.get(); }
    public void restoreTextWithMnemonic(Presentation presentation) { text = presentation.text; }
    public String getText() { return text.get(); }
    public void setDescription(String value) { description = () -> value; }
    public void setDescription(Supplier<String> value) { description = value == null ? NULL_STRING : value; }
    public void setDescriptionSupplier(Supplier<String> value) { setDescription(value); }
    public String getDescription() { return description.get(); }
}
