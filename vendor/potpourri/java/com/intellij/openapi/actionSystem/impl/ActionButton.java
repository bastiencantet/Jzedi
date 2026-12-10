package com.intellij.openapi.actionSystem.impl;

import com.intellij.ide.DataManager;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.Presentation;
import java.awt.BorderLayout;
import java.awt.Dimension;
import javax.swing.JButton;
import javax.swing.JPanel;

public class ActionButton extends JPanel {
    private final AnAction action;
    private final JButton button;
    public ActionButton(AnAction action, Presentation presentation, String place, Dimension minimumSize) {
        super(new BorderLayout());
        this.action = action;
        button = new JButton(label(action, presentation), presentation.getIcon());
        button.setToolTipText(presentation.getDescription());
        setEnabled(presentation.isEnabled());
        setVisible(presentation.isVisible());
        if (minimumSize != null) setMinimumSize(new Dimension(minimumSize));
        add(button, BorderLayout.CENTER);
        button.addActionListener(ignored -> {
            var context = DataManager.getInstance().getDataContext(this);
            var event = AnActionEvent.forToolbar(action, place, context);
            event.getPresentation().copyFrom(presentation);
            action.update(event);
            if (event.getPresentation().isEnabledAndVisible()) action.actionPerformed(event);
        });
    }

    public AnAction getAction() { return action; }
    public javax.swing.Icon getIcon() { return button.getIcon(); }

    @Override public void setEnabled(boolean enabled) {
        super.setEnabled(enabled);
        if (button != null) button.setEnabled(enabled);
    }

    private static String label(AnAction action, Presentation presentation) {
        String text = presentation.getText();
        if (text == null || text.isBlank()) text = presentation.getDescription();
        return text == null || text.isBlank() ? action.getClass().getSimpleName() : text;
    }
}
