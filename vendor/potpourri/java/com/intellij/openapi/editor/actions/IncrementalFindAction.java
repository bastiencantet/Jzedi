package com.intellij.openapi.editor.actions;

import com.intellij.openapi.util.Key;

public abstract class IncrementalFindAction {
    public static final Key<Boolean> SEARCH_DISABLED = Key.create("editor.search.disabled");
}
