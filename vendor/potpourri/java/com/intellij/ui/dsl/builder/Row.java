package com.intellij.ui.dsl.builder;

import java.awt.event.ActionEvent;
import javax.swing.*;
import kotlin.jvm.functions.Function1;

public interface Row {
    <T extends JComponent> Cell<T> cell(T component);
    Row resizableRow();
    Panel panel(Function1<? super Panel, ?> content);

    default Cell<JButton> button(String text, Function1<? super ActionEvent, ?> action) {
        var button = new JButton(text);
        button.addActionListener(event -> action.invoke(event));
        return cell(button);
    }

    default Cell<JButton> button(String text, com.intellij.openapi.actionSystem.AnAction action, String place) {
        var button = new JButton(text, action.getTemplatePresentation().getIcon());
        button.addActionListener(event -> com.intellij.openapi.actionSystem.ex.ActionUtil
            .invokeAction(action, button, place, null, null));
        return cell(button);
    }

    default Cell<JLabel> label(String text) { return cell(new JLabel(text)); }
    default Cell<JTextField> textField() { return cell(new JTextField()); }
    default Cell<JPasswordField> passwordField() { return cell(new JPasswordField()); }
    default Cell<JCheckBox> checkBox(String text) { return cell(new JCheckBox(text)); }
}
