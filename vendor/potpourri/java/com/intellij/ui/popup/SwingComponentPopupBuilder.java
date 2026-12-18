package com.intellij.ui.popup;

import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.popup.ActiveIcon;
import com.intellij.openapi.ui.popup.ComponentPopupBuilder;
import com.intellij.openapi.ui.popup.IconButton;
import com.intellij.openapi.ui.popup.JBPopup;
import com.intellij.openapi.ui.popup.JBPopupListener;
import com.intellij.openapi.ui.popup.MouseChecker;
import com.intellij.openapi.util.Computable;
import com.intellij.openapi.util.Condition;
import com.intellij.openapi.util.Pair;
import com.intellij.util.Processor;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.event.ActionListener;
import java.util.List;
import java.util.Objects;
import javax.swing.JComponent;
import javax.swing.KeyStroke;
import javax.swing.SwingConstants;

public final class SwingComponentPopupBuilder implements ComponentPopupBuilder {
    private final JComponent content;
    private final JComponent focus;
    private final SwingPopup.Options options = new SwingPopup.Options();
    private boolean created;

    public SwingComponentPopupBuilder(JComponent content, JComponent focus) {
        this.content = Objects.requireNonNull(content);
        this.focus = focus;
    }

    @Override public ComponentPopupBuilder setTitle(String value) { options.title = value; return this; }
    @Override public ComponentPopupBuilder setResizable(boolean value) { options.resizable = value; return this; }
    @Override public ComponentPopupBuilder setMovable(boolean value) { options.movable = value; return this; }
    @Override public ComponentPopupBuilder setRequestFocus(boolean value) { options.requestFocus = value; return this; }
    @Override public ComponentPopupBuilder setFocusable(boolean value) { options.focusable = value; return this; }
    @Override public ComponentPopupBuilder setRequestFocusCondition(Project project, Condition<? super Project> condition) {
        setProject(project);
        options.focusCondition = condition;
        return this;
    }
    @Override public ComponentPopupBuilder setDimensionServiceKey(Project project, String key, boolean useLocation) {
        setProject(project);
        options.dimensionKey = key;
        options.storeLocation = useLocation;
        return this;
    }
    @Override public ComponentPopupBuilder setCancelCallback(Computable<Boolean> value) { options.cancelCallback = value; return this; }
    @Override public ComponentPopupBuilder setCancelOnClickOutside(boolean value) { options.cancelOutside = value; return this; }
    @Override public ComponentPopupBuilder addListener(JBPopupListener value) { options.listeners.add(Objects.requireNonNull(value)); return this; }
    @Override public ComponentPopupBuilder setCancelOnMouseOutCallback(MouseChecker value) { options.mouseOut = value; return this; }
    @Override public ComponentPopupBuilder setCancelButton(IconButton value) { options.cancelButton = value; return this; }
    @Override public ComponentPopupBuilder setCancelOnOtherWindowOpen(boolean value) { options.cancelOnOtherWindow = value; return this; }
    @Override public ComponentPopupBuilder setTitleIcon(ActiveIcon value) { options.titleIcon = value; return this; }
    @Override public ComponentPopupBuilder setCancelKeyEnabled(boolean value) { options.escape = value; return this; }
    @Override public ComponentPopupBuilder setLocateByContent(boolean value) { options.locateByContent = value; return this; }
    @Override public ComponentPopupBuilder setLocateWithinScreenBounds(boolean value) { options.fitScreen = value; return this; }
    @Override public ComponentPopupBuilder setMinSize(Dimension value) { options.minimum = new Dimension(value); return this; }
    @Override public ComponentPopupBuilder setStretchToOwnerWidth(boolean value) { options.stretchWidth = value; return this; }
    @Override public ComponentPopupBuilder setStretchToOwnerHeight(boolean value) { options.stretchHeight = value; return this; }
    @Override public ComponentPopupBuilder setAlpha(float value) {
        if (!(value >= 0 && value <= 1)) throw new IllegalArgumentException("Popup opacity is outside [0, 1]");
        options.alpha = value;
        return this;
    }
    @Override public ComponentPopupBuilder setProject(Project project) { options.project = project; return this; }
    @Override public ComponentPopupBuilder addUserData(Object value) { options.userData.add(Objects.requireNonNull(value)); return this; }
    @Override public ComponentPopupBuilder setModalContext(boolean value) { options.modalContext = value; return this; }
    @Override public ComponentPopupBuilder setFocusOwners(Component[] value) { options.focusOwners = value.clone(); return this; }
    @Override public ComponentPopupBuilder setAdText(String value) { return setAdText(value, SwingConstants.LEADING); }
    @Override public ComponentPopupBuilder setAdText(String value, int alignment) { options.adText = value; options.adAlignment = alignment; return this; }
    @Override public ComponentPopupBuilder setAdvertiser(JComponent value) { options.advertiser = value; return this; }
    @Override public ComponentPopupBuilder setShowShadow(boolean value) { options.shadow = value; return this; }
    @Override public ComponentPopupBuilder setCouldPin(Processor<? super JBPopup> value) { options.pin = value; return this; }
    @Override public ComponentPopupBuilder setKeyboardActions(List<? extends Pair<ActionListener, KeyStroke>> value) {
        options.shortcuts.clear();
        options.shortcuts.addAll(value);
        return this;
    }
    @Override public ComponentPopupBuilder setSettingButtons(Component value) { options.settings = value; return this; }
    @Override public ComponentPopupBuilder setMayBeParent(boolean value) { options.mayBeParent = value; return this; }
    @Override public ComponentPopupBuilder setCancelOnWindowDeactivation(boolean value) { options.cancelOnDeactivation = value; return this; }
    @Override public ComponentPopupBuilder setShowBorder(boolean value) { options.border = value; return this; }
    @Override public ComponentPopupBuilder setBorderColor(Color value) { options.borderColor = value; return this; }
    @Override public ComponentPopupBuilder setOkHandler(Runnable value) { options.okHandler = value; return this; }

    @Override public JBPopup createPopup() {
        if (created) throw new IllegalStateException("This popup builder already owns a popup");
        var result = new SwingPopup(content, focus, options);
        created = true;
        return result;
    }
}
