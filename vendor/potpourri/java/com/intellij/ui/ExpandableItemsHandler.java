package com.intellij.ui;

import com.intellij.openapi.util.Key;
import java.util.Collection;

public interface ExpandableItemsHandler<T> {
    Key<Boolean> IGNORE_MOUSE_HOVER = Key.create("IGNORE_MOUSE_HOVER");
    Key<Boolean> IGNORE_ITEM_SELECTION = Key.create("IGNORE_ITEM_SELECTION");
    Key<Boolean> RENDERER_DISABLED = Key.create("EXPANDABLE_ITEM_RENDERER_DISABLED");
    Key<Boolean> EXPANDED_RENDERER = Key.create("ExpandedRenderer");
    Key<Boolean> USE_RENDERER_BOUNDS = Key.create("UseRendererBounds");

    void setEnabled(boolean enabled);
    boolean isEnabled();
    Collection<T> getExpandedItems();
}
