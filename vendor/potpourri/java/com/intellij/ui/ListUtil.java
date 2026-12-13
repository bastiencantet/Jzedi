package com.intellij.ui;

import com.intellij.openapi.util.Condition;
import java.util.ArrayList;
import java.util.List;
import javax.swing.DefaultListModel;
import javax.swing.JList;

public final class ListUtil {
    private ListUtil() {}

    public static <T> List<T> removeSelectedItems(JList<T> list) {
        return removeSelectedItems(list, null);
    }

    public static <T> List<T> removeSelectedItems(JList<T> list, Condition<? super T> condition) {
        var selected = list.getSelectedIndices();
        List<T> removed = new ArrayList<>();
        if (selected.length == 0) return removed;
        var model = list.getModel();
        for (int index : selected) {
            int current = index - removed.size();
            if (current < 0 || current >= model.getSize()) continue;
            T item = model.getElementAt(current);
            if (condition != null && !condition.value(item)) continue;
            if (model instanceof DefaultListModel<?> swing) swing.remove(current);
            else if (model instanceof CollectionListModel<?> collection) collection.remove(current);
            else throw new IllegalArgumentException("List model does not support removal");
            removed.add(item);
        }
        if (model.getSize() == 0) list.clearSelection();
        else if (list.getSelectedValue() == null) list.setSelectedIndex(Math.min(selected[0], model.getSize() - 1));
        return removed;
    }
}
