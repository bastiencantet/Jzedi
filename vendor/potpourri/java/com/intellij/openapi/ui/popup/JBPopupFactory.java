package com.intellij.openapi.ui.popup;

import com.intellij.openapi.actionSystem.ActionGroup;
import com.intellij.openapi.actionSystem.ActionPlaces;
import com.intellij.openapi.actionSystem.DataContext;
import com.intellij.openapi.actionSystem.impl.PresentationFactory;
import com.intellij.ui.popup.ActionPopupOptions;
import com.intellij.ui.popup.PopupFactoryImpl;

public final class JBPopupFactory {
    private static final JBPopupFactory INSTANCE = new JBPopupFactory();
    private JBPopupFactory() {}

    public enum ActionSelectionAid { NUMBERING, ALPHA_NUMBERING, SPEEDSEARCH, MNEMONICS }

    public static JBPopupFactory getInstance() { return INSTANCE; }

    public ListPopup createActionGroupPopup(String title, ActionGroup group, DataContext context,
                                             ActionSelectionAid selectionAid, boolean showDisabled) {
        return createActionGroupPopup(title, group, context, selectionAid, showDisabled, ActionPlaces.getPopupPlace(null));
    }

    public ListPopup createActionGroupPopup(String title, ActionGroup group, DataContext context,
                                             ActionSelectionAid selectionAid, boolean showDisabled, String place) {
        return new PopupFactoryImpl.ActionGroupPopup(null, title, group, context, place,
                new PresentationFactory(), ActionPopupOptions.Companion.empty(), null, showDisabled);
    }
}
