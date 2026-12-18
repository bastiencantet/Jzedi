package com.intellij.codeInsight.lookup;

import java.util.EventObject;

public final class LookupEvent extends EventObject {
    private final LookupElement item;
    private final char completionChar;
    private final boolean explicitCancellation;

    public LookupEvent(Lookup lookup, boolean explicitlyCanceled) {
        this(lookup, null, Lookup.AUTO_INSERT_SELECT_CHAR, explicitlyCanceled);
    }

    public LookupEvent(Lookup lookup, LookupElement item, char completionChar) {
        this(lookup, item, completionChar, false);
    }

    private LookupEvent(Lookup lookup, LookupElement item, char completionChar, boolean explicitCancellation) {
        super(lookup);
        this.item = item;
        this.completionChar = completionChar;
        this.explicitCancellation = explicitCancellation;
    }

    public Lookup getLookup() { return (Lookup) getSource(); }
    public LookupElement getItem() { return item; }
    public char getCompletionChar() { return completionChar; }
    public boolean isCanceledExplicitly() { return explicitCancellation; }
    public static boolean isSpecialCompletionChar(char c) {
        return c == Lookup.NORMAL_SELECT_CHAR || c == Lookup.REPLACE_SELECT_CHAR
                || c == Lookup.COMPLETE_STATEMENT_SELECT_CHAR || c == Lookup.AUTO_INSERT_SELECT_CHAR;
    }
}
