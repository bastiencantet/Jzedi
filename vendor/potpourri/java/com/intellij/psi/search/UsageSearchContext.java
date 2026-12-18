package com.intellij.psi.search;

public interface UsageSearchContext {
    short IN_CODE = 1, IN_COMMENTS = 2, IN_STRINGS = 4, IN_FOREIGN_LANGUAGES = 8, IN_PLAIN_TEXT = 16, ANY = 255;
}
