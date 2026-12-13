package com.intellij.navigation;

import com.intellij.pom.Navigatable;

public interface NavigationItem extends Navigatable {
    NavigationItem[] EMPTY_NAVIGATION_ITEM_ARRAY = new NavigationItem[0];

    String getName();
    ItemPresentation getPresentation();
}
