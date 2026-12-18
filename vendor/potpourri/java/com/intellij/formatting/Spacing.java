package com.intellij.formatting;

import com.intellij.openapi.util.TextRange;
import java.util.List;

public abstract class Spacing {
    static final class Rule extends Spacing {
        final int min, max, lines, blanks, preferred;
        final boolean keep;
        List<TextRange> dependencies = List.of();
        DependentSpacingRule condition;
        boolean firstColumn;
        Rule(int min, int max, int lines, boolean keep, int blanks, int preferred) {
            this.min = min;
            this.max = max;
            this.lines = lines;
            this.keep = keep;
            this.blanks = blanks;
            this.preferred = preferred;
        }
    }
    private static final Spacing READ_ONLY = new Spacing() {};
    public static Spacing getReadOnlySpacing() { return READ_ONLY; }
    public static Spacing createSpacing(int min, int max, int lines, boolean keep, int blanks) {
        return createSpacing(min, max, lines, keep, blanks, lines);
    }
    public static Spacing createSpacing(int min, int max, int lines, boolean keep, int blanks, int preferred) {
        return new Rule(min, max, lines, keep, blanks, preferred);
    }
    public static Spacing createDependentLFSpacing(int min, int max, TextRange range, boolean keep, int blanks) {
        return createDependentLFSpacing(min, max, List.of(range), keep, blanks);
    }
    public static Spacing createDependentLFSpacing(int min, int max, List<TextRange> ranges, boolean keep, int blanks) {
        var rule = new Rule(min, max, 0, keep, blanks, 0);
        rule.dependencies = List.copyOf(ranges);
        rule.condition = DependentSpacingRule.DEFAULT;
        return rule;
    }
    public static Spacing createDependentLFSpacing(int min, int max, TextRange range, boolean keep, int blanks, DependentSpacingRule condition) {
        var rule = (Rule) createDependentLFSpacing(min, max, range, keep, blanks);
        rule.condition = condition;
        return rule;
    }
    public static Spacing createSafeSpacing(boolean keep, int blanks) {
        return createSpacing(1, Integer.MAX_VALUE, 0, keep, blanks);
    }
    public static Spacing createKeepingFirstColumnSpacing(int min, int max, boolean keep, int blanks) {
        var rule = new Rule(min, max, 0, keep, blanks, 0);
        rule.firstColumn = true;
        return rule;
    }
}
