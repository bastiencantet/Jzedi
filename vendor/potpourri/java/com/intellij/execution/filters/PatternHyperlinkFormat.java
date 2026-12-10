package com.intellij.execution.filters;

import java.util.regex.Pattern;

public record PatternHyperlinkFormat(Pattern pattern, boolean zeroBasedLine, boolean zeroBasedColumn,
                                     PatternHyperlinkPart... parts) {
    public PatternHyperlinkFormat {
        parts = parts.clone();
    }

    @Override public PatternHyperlinkPart[] parts() { return parts.clone(); }
}
