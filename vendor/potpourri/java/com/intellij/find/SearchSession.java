package com.intellij.find;

import com.intellij.openapi.actionSystem.DataKey;

public interface SearchSession {
    DataKey<SearchSession> KEY = DataKey.create("search.replace.session");
    String INCORRECT_REGEXP_MESSAGE_KEY = "find.incorrect.regexp";

    FindModel getFindModel();
    SearchReplaceComponent getComponent();
    boolean hasMatches();
    void searchForward();
    void searchBackward();
    void close();
    default boolean isSearchInProgress() { return false; }
}
