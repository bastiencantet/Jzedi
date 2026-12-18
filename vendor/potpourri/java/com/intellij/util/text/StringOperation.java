package com.intellij.util.text;

import com.intellij.openapi.util.TextRange;
import java.util.Collection;
import java.util.Comparator;
import java.util.Objects;

public final class StringOperation {
    private final TextRange range;
    private final String replacement;

    private StringOperation(TextRange range, CharSequence replacement) {
        this.range = Objects.requireNonNull(range);
        this.replacement = replacement.toString();
    }

    public TextRange getRange() { return range; }
    public CharSequence getReplacement() { return replacement; }
    public static StringOperation replace(TextRange range, CharSequence text) { return new StringOperation(range, text); }
    public static StringOperation replace(int start, int end, CharSequence text) {
        return replace(TextRange.create(start, end), text);
    }
    public static StringOperation insert(int offset, CharSequence text) { return replace(offset, offset, text); }
    public static StringOperation remove(TextRange range) { return replace(range, ""); }
    public static StringOperation remove(int start, int end) { return replace(start, end, ""); }

    public static CharSequence applyOperations(CharSequence source, Collection<StringOperation> operations) {
        var ordered = operations.stream().sorted(Comparator.comparingInt(op -> op.range.getStartOffset())).toList();
        var result = new StringBuilder(source.length());
        int previous = 0;
        for (var operation : ordered) {
            var range = operation.range;
            if (range.getStartOffset() < previous || range.getEndOffset() > source.length())
                throw new IllegalArgumentException("Text operations overlap or extend beyond the source");
            result.append(source, previous, range.getStartOffset()).append(operation.replacement);
            previous = range.getEndOffset();
        }
        return result.append(source, previous, source.length());
    }

    @Override public boolean equals(Object other) {
        return other instanceof StringOperation operation && range.equals(operation.range) && replacement.equals(operation.replacement);
    }

    @Override public int hashCode() { return Objects.hash(range, replacement); }
}
