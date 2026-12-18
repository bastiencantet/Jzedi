package com.intellij.openapi.ui.popup.util;

import com.intellij.openapi.ui.popup.ListPopupStep;
import com.intellij.openapi.ui.popup.ListSeparator;
import com.intellij.openapi.ui.popup.PopupStep;
import java.awt.Color;
import java.util.Arrays;
import java.util.Collections;
import java.util.ArrayList;
import java.util.List;
import javax.swing.Icon;

public class BaseListPopupStep<T> extends BaseStep<T> implements ListPopupStep<T> {
    private String title;
    private List<T> values = List.of();
    private List<? extends Icon> icons = List.of();
    private int defaultIndex = -1;

    protected BaseListPopupStep() {}
    @SafeVarargs public BaseListPopupStep(String title, T... values) { this(title, Arrays.asList(values)); }
    public BaseListPopupStep(String title, List<? extends T> values) { this(title, values, List.of()); }
    public BaseListPopupStep(String title, T[] values, Icon[] icons) { this(title, Arrays.asList(values), Arrays.asList(icons)); }
    public BaseListPopupStep(String title, List<? extends T> values, Icon icon) { this(title, values, Collections.nCopies(values.size(), icon)); }
    public BaseListPopupStep(String title, List<? extends T> values, List<? extends Icon> icons) { init(title, values, icons); }

    protected final void init(String title, List<? extends T> values, List<? extends Icon> icons) {
        this.title = title;
        this.values = Collections.unmodifiableList(new ArrayList<>(values));
        this.icons = icons == null ? List.of() : Collections.unmodifiableList(new ArrayList<>(icons));
    }
    @Override public final String getTitle() { return title; }
    @Override public final List<T> getValues() { return values; }
    @Override public PopupStep<?> onChosen(T value, boolean finalChoice) { return FINAL_CHOICE; }
    @Override public Icon getIconFor(T value) {
        int index = values.indexOf(value);
        return index >= 0 && index < icons.size() ? icons.get(index) : null;
    }
    public Color getBackgroundFor(T value) { return null; }
    public Color getForegroundFor(T value) { return null; }
    @Override public String getTextFor(T value) { return String.valueOf(value); }
    @Override public ListSeparator getSeparatorAbove(T value) { return null; }
    @Override public boolean isSelectable(T value) { return true; }
    @Override public boolean hasSubstep(T value) { return false; }
    @Override public void canceled() {}
    public void setDefaultOptionIndex(int index) { defaultIndex = index; }
    @Override public int getDefaultOptionIndex() { return defaultIndex; }
    public boolean isLazyUiSnapshot() { return false; }
}
