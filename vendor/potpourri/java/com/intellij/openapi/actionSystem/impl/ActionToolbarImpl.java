package com.intellij.openapi.actionSystem.impl;

import com.intellij.openapi.actionSystem.ActionGroup;
import com.intellij.openapi.actionSystem.SwingActionToolbar;
import com.intellij.openapi.actionSystem.ex.ActionButtonLook;
import kotlin.jvm.internal.DefaultConstructorMarker;

public class ActionToolbarImpl extends SwingActionToolbar {
    public ActionToolbarImpl(String place, ActionGroup group, boolean horizontal) {
        super(place, group, horizontal);
    }

    public ActionToolbarImpl(String place, ActionGroup group, boolean horizontal, boolean decorateButtons,
                             boolean register, int mask, DefaultConstructorMarker marker) {
        this(place, group, horizontal);
        setBorderPainted((mask & 8) == 0 && decorateButtons);
    }

    public void setCustomButtonLook(ActionButtonLook look) {
        setBorderPainted(!(look instanceof FieldInplaceActionButtonLook));
    }

    public void setReservePlaceAutoPopupIcon(boolean reserve) {
        // Swing's toolbar always lays out the visible actions without an overflow indicator.
    }
}
