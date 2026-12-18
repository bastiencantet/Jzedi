package com.intellij.openapi.ui.popup.util;

import com.intellij.openapi.ui.popup.MnemonicNavigationFilter;
import com.intellij.openapi.ui.popup.PopupStep;
import com.intellij.openapi.ui.popup.SpeedSearchFilter;

public abstract class BaseStep<T> implements PopupStep<T>, SpeedSearchFilter<T>, MnemonicNavigationFilter<T> {
    private Runnable finalRunnable;

    @Override public boolean isSpeedSearchEnabled() { return false; }
    @Override public boolean isAutoSelectionEnabled() { return true; }
    @Override public SpeedSearchFilter<T> getSpeedSearchFilter() { return this; }
    @Override public String getIndexedString(T value) { return getTextFor(value); }
    @Override public boolean isMnemonicsNavigationEnabled() { return false; }
    @Override public int getMnemonicPos(T value) { return -1; }
    @Override public MnemonicNavigationFilter<T> getMnemonicNavigationFilter() { return this; }
    @Override public Runnable getFinalRunnable() { return finalRunnable; }
    public PopupStep<?> doFinalStep(Runnable runnable) { finalRunnable = runnable; return FINAL_CHOICE; }
}
