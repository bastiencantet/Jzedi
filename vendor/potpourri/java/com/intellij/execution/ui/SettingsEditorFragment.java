package com.intellij.execution.ui;

import com.intellij.openapi.options.SettingsEditor;
import java.util.function.BiConsumer;
import java.util.function.Predicate;
import javax.swing.JComponent;

public class SettingsEditorFragment<S, C extends JComponent> extends SettingsEditor<S> {
    private final String id;
    private final String name;
    private final String group;
    protected final C myComponent;
    private final BiConsumer<? super S, ? super C> reset;
    private final BiConsumer<? super S, ? super C> apply;
    private final Predicate<? super S> initialSelection;
    private boolean selected;

    public SettingsEditorFragment(String id, String name, String group, C component,
            BiConsumer<? super S, ? super C> reset, BiConsumer<? super S, ? super C> apply,
            Predicate<? super S> initialSelection) {
        this.id = id;
        this.name = name;
        this.group = group;
        this.myComponent = component;
        this.reset = reset;
        this.apply = apply;
        this.initialSelection = initialSelection;
    }

    public String getId() { return id; }
    public String getName() { return name; }
    public String getGroup() { return group; }
    public C component() { return myComponent; }
    public boolean isSelected() { return selected; }
    public boolean isInitiallyVisible(S settings) { return initialSelection.test(settings); }
    public void setSelected(boolean value) {
        selected = value;
        myComponent.setVisible(value);
    }

    @Override protected JComponent createEditor() { return myComponent; }
    @Override protected void resetEditorFrom(S settings) { reset.accept(settings, myComponent); }
    @Override protected void applyEditorTo(S settings) { apply.accept(settings, myComponent); }
}
