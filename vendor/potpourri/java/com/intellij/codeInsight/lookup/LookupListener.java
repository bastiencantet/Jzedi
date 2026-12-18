package com.intellij.codeInsight.lookup;

import java.util.EventListener;

public interface LookupListener extends EventListener {
    default void lookupShown(LookupEvent event) {}
    default boolean beforeItemSelected(LookupEvent event) { return true; }
    default void itemSelected(LookupEvent event) {}
    default void lookupCanceled(LookupEvent event) {}
    default void currentItemChanged(LookupEvent event) {}
    default void uiRefreshed() {}
    default void focusDegreeChanged() {}
    default void firstElementShown() {}
}
