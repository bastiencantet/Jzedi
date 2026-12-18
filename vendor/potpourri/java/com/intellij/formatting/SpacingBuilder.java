package com.intellij.formatting;

import com.intellij.lang.Language;
import com.intellij.psi.codeStyle.CodeStyleSettings;
import com.intellij.psi.codeStyle.CommonCodeStyleSettings;
import com.intellij.psi.tree.IElementType;
import com.intellij.psi.tree.TokenSet;
import java.util.ArrayList;
import java.util.function.Function;

public class SpacingBuilder {
    private final CommonCodeStyleSettings settings;
    private final ArrayList<Rule> rules = new ArrayList<>();
    private record Rule(TokenSet left, TokenSet right, TokenSet parent, boolean either, Function<Block,Spacing> value) {
        boolean matches(IElementType p, IElementType l, IElementType r) {
            if (parent != null && !parent.contains(p)) return false;
            boolean a = left == null || l != null && left.contains(l);
            boolean b = right == null || r != null && right.contains(r);
            return either ? a || b : a && b;
        }
    }
    public SpacingBuilder(CodeStyleSettings settings, Language language) { this(settings.getCommonSettings(language)); }
    public SpacingBuilder(CommonCodeStyleSettings settings) { this.settings = settings; }
    private static TokenSet set(TokenSet types) { return types; }
    private static TokenSet set(IElementType type) { return TokenSet.create(type); }
    private RuleBuilder rule(TokenSet left, TokenSet right, TokenSet parent, boolean either) {
        return new RuleBuilder(value -> rules.add(new Rule(left, right, parent, either, value)));
    }
    public RuleBuilder after(IElementType a) { return rule(set(a), null, null, false); }
    public RuleBuilder after(TokenSet a) { return rule(set(a), null, null, false); }
    public RuleBuilder afterInside(IElementType a, IElementType p) { return rule(set(a), null, set(p), false); }
    public RuleBuilder afterInside(IElementType a, TokenSet p) { return rule(set(a), null, set(p), false); }
    public RuleBuilder afterInside(TokenSet a, IElementType p) { return rule(set(a), null, set(p), false); }
    public RuleBuilder afterInside(TokenSet a, TokenSet p) { return rule(set(a), null, set(p), false); }
    public RuleBuilder before(IElementType a) { return rule(null, set(a), null, false); }
    public RuleBuilder before(TokenSet a) { return rule(null, set(a), null, false); }
    public RuleBuilder beforeInside(IElementType a, IElementType p) { return rule(null, set(a), set(p), false); }
    public RuleBuilder beforeInside(IElementType a, TokenSet p) { return rule(null, set(a), set(p), false); }
    public RuleBuilder beforeInside(TokenSet a, IElementType p) { return rule(null, set(a), set(p), false); }
    public RuleBuilder beforeInside(TokenSet a, TokenSet p) { return rule(null, set(a), set(p), false); }
    public RuleBuilder around(IElementType a) { return rule(set(a), set(a), null, true); }
    public RuleBuilder around(TokenSet a) { return rule(set(a), set(a), null, true); }
    public RuleBuilder aroundInside(IElementType a, IElementType p) { return rule(set(a), set(a), set(p), true); }
    public RuleBuilder aroundInside(IElementType a, TokenSet p) { return rule(set(a), set(a), set(p), true); }
    public RuleBuilder aroundInside(TokenSet a, IElementType p) { return rule(set(a), set(a), set(p), true); }
    public RuleBuilder aroundInside(TokenSet a, TokenSet p) { return rule(set(a), set(a), set(p), true); }
    public RuleBuilder between(IElementType a, IElementType b) { return rule(set(a), set(b), null, false); }
    public RuleBuilder between(IElementType a, TokenSet b) { return rule(set(a), set(b), null, false); }
    public RuleBuilder between(TokenSet a, IElementType b) { return rule(set(a), set(b), null, false); }
    public RuleBuilder between(TokenSet a, TokenSet b) { return rule(set(a), set(b), null, false); }
    public RuleBuilder betweenInside(IElementType a, IElementType b, IElementType p) { return rule(set(a), set(b), set(p), false); }
    public RuleBuilder betweenInside(IElementType a, IElementType b, TokenSet p) { return rule(set(a), set(b), set(p), false); }
    public RuleBuilder betweenInside(IElementType a, TokenSet b, IElementType p) { return rule(set(a), set(b), set(p), false); }
    public RuleBuilder betweenInside(IElementType a, TokenSet b, TokenSet p) { return rule(set(a), set(b), set(p), false); }
    public RuleBuilder betweenInside(TokenSet a, IElementType b, IElementType p) { return rule(set(a), set(b), set(p), false); }
    public RuleBuilder betweenInside(TokenSet a, IElementType b, TokenSet p) { return rule(set(a), set(b), set(p), false); }
    public RuleBuilder betweenInside(TokenSet a, TokenSet b, IElementType p) { return rule(set(a), set(b), set(p), false); }
    public RuleBuilder betweenInside(TokenSet a, TokenSet b, TokenSet p) { return rule(set(a), set(b), set(p), false); }
    public SpacingBuilder append(SpacingBuilder other) { rules.addAll(other.rules); return this; }
    public Spacing getSpacing(Block block, IElementType parent, IElementType left, IElementType right) {
        for (var rule : rules) if (rule.matches(parent, left, right)) return rule.value.apply(block);
        return null;
    }
    public Spacing getSpacing(Block parent, Block left, Block right) {
        return getSpacing(parent, ASTBlock.getElementType(parent), ASTBlock.getElementType(left), ASTBlock.getElementType(right));
    }
    public final class RuleBuilder {
        private final java.util.function.Consumer<Function<Block,Spacing>> add;
        private RuleBuilder(java.util.function.Consumer<Function<Block,Spacing>> add) { this.add = add; }
        public SpacingBuilder none() { return spaces(0); }
        public SpacingBuilder spaceIf(boolean value) { return spaces(value ? 1 : 0); }
        public SpacingBuilder spaceIf(boolean value, boolean keep) { return spaces(value ? 1 : 0, keep); }
        public SpacingBuilder spaces(int count) { return spaces(count, settings.KEEP_LINE_BREAKS); }
        public SpacingBuilder spaces(int count, boolean keep) { return spacing(count, count, 0, keep, settings.KEEP_BLANK_LINES_IN_CODE); }
        public SpacingBuilder blankLines(int count) { return spacing(0, 0, count + 1, true, settings.KEEP_BLANK_LINES_IN_CODE); }
        public SpacingBuilder lineBreakInCodeIf(boolean value) { return value ? lineBreakInCode() : SpacingBuilder.this; }
        public SpacingBuilder lineBreakInCode() { return blankLines(0); }
        public SpacingBuilder lineBreakOrForceSpace(boolean line, boolean keep) { return line ? lineBreakInCode() : spaces(1, keep); }
        public SpacingBuilder spacing(int min, int max, int lines, boolean keep, int blanks) {
            add.accept(parent -> Spacing.createSpacing(min, max, lines, keep, blanks));
            return SpacingBuilder.this;
        }
        public SpacingBuilder parentDependentLFSpacing(int min, int max, boolean keep, int blanks) {
            add.accept(parent -> Spacing.createDependentLFSpacing(min, max, parent.getTextRange(), keep, blanks));
            return SpacingBuilder.this;
        }
    }
}
