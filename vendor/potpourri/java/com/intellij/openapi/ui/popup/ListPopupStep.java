package com.intellij.openapi.ui.popup;

import java.util.List;
import javax.swing.Icon;

public interface ListPopupStep<T> extends PopupStep<T> {
    List<T> getValues();
    boolean isSelectable(T value);
    default boolean isFinal(T value) { return !hasSubstep(value); }
    Icon getIconFor(T value);
    default Icon getSelectedIconFor(T value) { return getIconFor(value); }
    String getTextFor(T value);
    ListSeparator getSeparatorAbove(T value);
    int getDefaultOptionIndex();
    default void addListener(ListPopupModelListener listener) {}
    default void removeListener(ListPopupModelListener listener) {}

    interface ListPopupModelListener { void onModelChanged(); }
}
