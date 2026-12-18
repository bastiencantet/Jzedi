package com.intellij.ui.dsl.builder;

import com.intellij.openapi.fileChooser.FileChooserDescriptorFactory;
import com.intellij.openapi.observable.properties.ObservableProperty;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.ComboBox;
import com.intellij.openapi.ui.TextComponentAccessor;
import com.intellij.openapi.ui.TextFieldWithBrowseButton;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.ui.JBIntSpinner;
import com.intellij.ui.components.ActionLink;
import com.intellij.ui.components.JBCheckBox;
import com.intellij.ui.components.JBTextField;
import java.awt.event.ActionEvent;
import javax.swing.*;
import kotlin.jvm.functions.Function1;
import kotlin.ranges.IntRange;

public interface Row extends CellBase {
    Row layout(RowLayout layout);
    Row visible(boolean visible);
    Row visibleIf(ObservableProperty<Boolean> condition);
    default Row visibleIf(com.intellij.ui.layout.ComponentPredicate condition) {
        CellBase.bindCondition(this, condition, Row::visible);
        return this;
    }
    <T extends JComponent> Cell<T> cell(T component);
    Row resizableRow();
    Row enabled(boolean enabled);
    default Row enabledIf(com.intellij.ui.layout.ComponentPredicate condition) {
        CellBase.bindCondition(this, condition, Row::enabled);
        return this;
    }
    default Row enabledIf(ObservableProperty<Boolean> condition) {
        return enabledIf(com.intellij.ui.layout.ComponentPredicate.Companion.fromObservableProperty(condition, null));
    }
    Row bottomGap(BottomGap gap);
    Row customize(com.intellij.ui.dsl.gridLayout.UnscaledGapsY gaps);
    Row topGap(TopGap gap);
    Placeholder placeholder();
    Panel panel(Function1<? super Panel, ?> content);

    default Cell<ActionLink> link(String text, Function1<? super ActionEvent, kotlin.Unit> action) {
        return cell(new ActionLink(text, action));
    }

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

    default Cell<JEditorPane> text(String text, int maxLineLength, HyperlinkEventAction action) {
        return cell(description(text, action));
    }

    static JEditorPane description(String text, HyperlinkEventAction action) {
        var editor = new JEditorPane("text/html", text);
        editor.setEditable(false);
        editor.setOpaque(false);
        editor.putClientProperty(JEditorPane.HONOR_DISPLAY_PROPERTIES, Boolean.TRUE);
        if (action != null) editor.addHyperlinkListener(event -> {
            if (event.getEventType() == javax.swing.event.HyperlinkEvent.EventType.ACTIVATED) {
                action.hyperlinkActivated(event);
            }
        });
        return editor;
    }

    default Cell<JEditorPane> comment(String text, int maxLineLength, HyperlinkEventAction action) {
        return text(text, maxLineLength, action);
    }

    static Cell<JEditorPane> text$default(Row row, String text, int maxLineLength, HyperlinkEventAction action,
                                          int mask, Object marker) {
        return row.text(text, (mask & 2) != 0 ? 70 : maxLineLength, (mask & 4) != 0 ? null : action);
    }

    static Cell<JEditorPane> comment$default(Row row, String text, int maxLineLength, HyperlinkEventAction action,
                                             int mask, Object marker) {
        return row.comment(text, (mask & 2) != 0 ? 70 : maxLineLength, (mask & 4) != 0 ? null : action);
    }

    default Cell<JLabel> icon(Icon icon) { return cell(new JLabel(icon)); }
    default Cell<JLabel> label(String text) { return cell(new JLabel(text)); }
    default Cell<JTextField> textField() { return cell(new JTextField()); }
    Cell<JBTextField> intTextField(IntRange range, Integer keyboardStep);

    static Cell<JBTextField> intTextField$default(Row row, IntRange range, Integer keyboardStep,
                                                 int mask, Object marker) {
        if (marker != null) throw new UnsupportedOperationException("Super calls with default arguments");
        return row.intTextField((mask & 1) != 0 ? null : range, (mask & 2) != 0 ? null : keyboardStep);
    }

    default Cell<JBIntSpinner> spinner(IntRange range, int step) {
        var control = new JBIntSpinner(range.getFirst(), range.getFirst(), range.getLast(), step);
        control.setOpaque(false);
        return cell(control);
    }

    static Cell<JBIntSpinner> spinner$default(Row row, IntRange range, int step, int mask, Object marker) {
        if (marker != null) throw new UnsupportedOperationException("Super calls with default arguments");
        return row.spinner(range, (mask & 2) != 0 ? 1 : step);
    }

    default Cell<TextFieldWithBrowseButton> textFieldWithBrowseButton(Project project,
            Function1<? super VirtualFile, String> chosenText) {
        var control = new TextFieldWithBrowseButton(new JTextField(16));
        var descriptor = FileChooserDescriptorFactory.createSingleFileNoJarsDescriptor();
        if (chosenText == null) control.addBrowseFolderListener(project, descriptor);
        else control.addBrowseFolderListener(project, descriptor, TextComponentAccessor.TEXT_FIELD_WHOLE_TEXT,
                chosenText::invoke);
        return cell(control);
    }

    static Cell<TextFieldWithBrowseButton> textFieldWithBrowseButton$default(Row row, Project project,
            Function1<? super VirtualFile, String> chosenText, int mask, Object marker) {
        return row.textFieldWithBrowseButton((mask & 1) != 0 ? null : project, (mask & 2) != 0 ? null : chosenText);
    }

    default Cell<JPasswordField> passwordField() { return cell(new JPasswordField()); }
    default <T> Cell<ComboBox<T>> comboBox(ComboBoxModel<T> model, ListCellRenderer<? super T> renderer) {
        var control = new ComboBox<>(model);
        if (renderer != null) control.setRenderer(renderer);
        return cell(control);
    }

    static <T> Cell<ComboBox<T>> comboBox$default(Row row, ComboBoxModel<T> model, ListCellRenderer<? super T> renderer,
                                                int mask, Object marker) {
        return row.comboBox(model, (mask & 2) != 0 ? null : renderer);
    }

    default <T> Cell<ComboBox<T>> comboBox(java.util.Collection<? extends T> items, ListCellRenderer<? super T> renderer) {
        var model = new DefaultComboBoxModel<T>();
        model.addAll(items);
        if (!items.isEmpty()) model.setSelectedItem(model.getElementAt(0));
        return comboBox(model, renderer);
    }

    static <T> Cell<ComboBox<T>> comboBox$default(Row row, java.util.Collection<? extends T> items,
                                                 ListCellRenderer<? super T> renderer, int mask, Object marker) {
        return row.comboBox(items, (mask & 2) != 0 ? null : renderer);
    }

    default Cell<JBCheckBox> checkBox(String text) { return cell(new JBCheckBox(text)); }
}
