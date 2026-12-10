package com.intellij.util;

import com.intellij.ide.DataManager;
import com.intellij.openapi.actionSystem.CommonDataKeys;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import javax.swing.AbstractAction;
import javax.swing.Action;
import javax.swing.JComponent;
import javax.swing.KeyStroke;

public final class EditSourceOnEnterKeyHandler {
    private static final String OPEN_SOURCE = "potpourri.openSelectedSource";

    private EditSourceOnEnterKeyHandler() {}

    public static void install(JComponent component) {
        component.getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT)
                .put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0), OPEN_SOURCE);
        component.getActionMap().put(OPEN_SOURCE, new AbstractAction("Open source") {
            @Override public boolean isEnabled() { return canOpen(component); }
            @Override public void actionPerformed(ActionEvent event) { open(component); }
        });
    }

    public static Action sourceAction(JComponent component) { return component.getActionMap().get(OPEN_SOURCE); }

    private static com.intellij.pom.Navigatable selected(JComponent component) {
        return CommonDataKeys.NAVIGATABLE.getData(DataManager.getInstance().getDataContext(component));
    }

    private static boolean canOpen(JComponent component) {
        var navigation = selected(component);
        return navigation != null && navigation.canNavigateToSource();
    }

    public static boolean open(JComponent component) {
        return open(component, true);
    }

    public static boolean open(JComponent component, boolean requestFocus) {
        var navigation = selected(component);
        if (navigation == null || !navigation.canNavigateToSource()) return false;
        navigation.navigate(requestFocus);
        return true;
    }
}
