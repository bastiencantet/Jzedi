package com.intellij.psi.formatter.common;

import com.intellij.formatting.FormattingRangesInfo;
import com.intellij.openapi.util.TextRange;
import java.util.List;

public interface ExtraRangesProvider {
    List<TextRange> getExtraRangesToFormat(FormattingRangesInfo ranges);
}
