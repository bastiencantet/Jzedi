package com.intellij.psi.codeStyle;

import com.intellij.openapi.util.TextRange;
import java.util.List;

public class ChangedRangesInfo {
    public final List<TextRange> insertedRanges;
    public final List<TextRange> allChangedRanges;
    public ChangedRangesInfo(List<TextRange> all, List<TextRange> inserted) {
        allChangedRanges = List.copyOf(all);
        insertedRanges = inserted == null ? null : List.copyOf(inserted);
    }
}
