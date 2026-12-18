package com.intellij.openapi.ui.popup;

public interface PopupStep<T> {
    PopupStep<?> FINAL_CHOICE = null;

    String getTitle();
    PopupStep<?> onChosen(T selected, boolean finalChoice);
    boolean hasSubstep(T selected);
    void canceled();
    boolean isMnemonicsNavigationEnabled();
    MnemonicNavigationFilter<T> getMnemonicNavigationFilter();
    boolean isSpeedSearchEnabled();
    SpeedSearchFilter<T> getSpeedSearchFilter();
    boolean isAutoSelectionEnabled();
    Runnable getFinalRunnable();
}
