package com.intellij.ui.popup.list;

import com.intellij.ui.popup.WizardPopup;
import javax.swing.JList;

public abstract class ListPopupImpl<T> extends WizardPopup {
    private final JList<T> list = new JList<>();

    public JList<T> getList() { return list; }
}
