package com.intellij.lang.parser;

import com.intellij.lang.PsiBuilder;
import com.intellij.lang.PsiParser;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.util.Key;
import com.intellij.psi.tree.IElementType;
import com.intellij.psi.tree.TokenSet;

import java.util.ArrayDeque;
import java.util.Objects;

/** Grammar-Kit operations backed by the lossless token builder and speculative markers. */
public class GeneratedParserUtilBase {
    public static final int _NONE_ = 0;
    public static final int _COLLAPSE_ = 1;
    public static final int _LEFT_ = 2;
    public static final int _LEFT_INNER_ = 4;
    public static final int _AND_ = 8;
    public static final int _NOT_ = 16;
    public static final int _UPPER_ = 32;

    private static final int MAX_RECURSION_LEVEL = Integer.getInteger("grammar.kit.gpub.max.level", 1000);
    private static final Key<State> STATE = Key.create("Grammar-Kit parser state");
    private static final int SIMPLE_SECTION = -1;

    @FunctionalInterface
    public interface Parser {
        boolean parse(PsiBuilder builder, int level);
    }

    public static final Parser TRUE_CONDITION = (builder, level) -> true;

    public static TokenSet create_token_set_(IElementType... types) {
        return TokenSet.create(types);
    }

    public static PsiBuilder adapt_builder_(IElementType root, PsiBuilder builder, PsiParser parser) {
        return adapt_builder_(root, builder, parser, null);
    }

    public static PsiBuilder adapt_builder_(IElementType root, PsiBuilder builder, PsiParser parser, TokenSet[] extendsSets) {
        Objects.requireNonNull(parser);
        State previous = builder.getUserData(STATE);
        if (previous != null && !previous.sections.isEmpty()) {
            throw new IllegalStateException("Cannot adapt a builder with open parser sections");
        }
        builder.putUserData(STATE, new State(Objects.requireNonNull(root), extendsSets));
        return builder;
    }

    public static int current_position_(PsiBuilder builder) {
        return builder.rawTokenIndex();
    }

    public static boolean eof(PsiBuilder builder, int level) { return builder.eof(); }

    public static boolean recursion_guard_(PsiBuilder builder, int level, String rule) {
        if (level <= MAX_RECURSION_LEVEL) return true;
        builder.mark().error("Maximum parser recursion level reached in " + rule);
        return false;
    }

    public static boolean empty_element_parsed_guard_(PsiBuilder builder, String rule, int previousPosition) {
        if (current_position_(builder) != previousPosition) return true;
        builder.error("Empty element parsed in " + rule + " at offset " + builder.getCurrentOffset());
        return false;
    }

    public static boolean nextTokenIs(PsiBuilder builder, IElementType type) {
        return builder.getTokenType() == Objects.requireNonNull(type);
    }

    public static boolean nextTokenIs(PsiBuilder builder, String name, IElementType... types) {
        var current = builder.getTokenType();
        for (var type : types) if (current != null && current == type) return true;
        if (name != null && !name.isEmpty()) addVariant(builder, name);
        return false;
    }

    public static void addVariant(PsiBuilder builder, String expected) {
        State state = state(builder);
        if (state.predicates != 0 || state.recovering) return;
        state.expected = expected;
        state.expectedAt = builder.rawTokenIndex();
    }

    public static boolean consumeToken(PsiBuilder builder, IElementType type) {
        if (!nextTokenIs(builder, type)) return false;
        builder.advanceLexer();
        return true;
    }

    public static boolean consumeTokenSmart(PsiBuilder builder, IElementType type) {
        return consumeToken(builder, type);
    }

    public static boolean consumeToken(PsiBuilder builder, String literal) {
        if (literal.isEmpty() || builder.eof()) return false;
        int start = builder.getCurrentOffset();
        CharSequence source = builder.getOriginalText();
        if (literal.length() > source.length() - start) return false;
        int end = start + literal.length();
        if (!literal.contentEquals(source.subSequence(start, end))) return false;
        int count = 0;
        while (builder.rawTokenTypeStart(count) < end) {
            IElementType token = builder.rawLookup(count);
            if (token == null || builder.isWhitespaceOrComment(token)) return false;
            count++;
        }
        if (builder.rawTokenTypeStart(count) != end) return false;
        while (count-- > 0) builder.advanceLexer();
        return true;
    }

    public static boolean consumeTokens(PsiBuilder builder, int pin, IElementType... types) {
        boolean result = true;
        boolean pinned = false;
        for (int i = 0; i < types.length; i++) {
            if (pin > 0 && i == pin) pinned = result;
            if (!result && !pinned) break;
            if (!consumeToken(builder, types[i])) {
                result = false;
                if (pin < 0 || pinned) report_error_(builder, false);
            }
        }
        return result || pinned;
    }

    public static boolean report_error_(PsiBuilder builder, boolean result) {
        if (result) return true;
        State state = state(builder);
        if (state.predicates == 0 && !state.recovering) {
            builder.getCurrentOffset(); // Position the error after any skipped trivia.
            int position = builder.rawTokenIndex();
            if (state.sectionErrorAt < position) {
                String name = state.expectedAt == position ? state.expected : null;
                builder.error(name == null ? "Expected input" : "Expected " + name);
                state.sectionErrorAt = position;
            }
        }
        return false;
    }

    public static PsiBuilder.Marker enter_section_(PsiBuilder builder) {
        return enter(builder, SIMPLE_SECTION, _NONE_, null);
    }

    public static PsiBuilder.Marker enter_section_(PsiBuilder builder, int level, int modifiers) {
        return enter_section_(builder, level, modifiers, null, null);
    }

    public static PsiBuilder.Marker enter_section_(PsiBuilder builder, int level, int modifiers, String name) {
        return enter_section_(builder, level, modifiers, null, name);
    }

    public static PsiBuilder.Marker enter_section_(
            PsiBuilder builder, int level, int modifiers, IElementType type, String name) {
        if (level < 0) throw new IllegalArgumentException("Negative parser level");
        return enter(builder, level, modifiers, type);
    }

    private static PsiBuilder.Marker enter(PsiBuilder builder, int level, int modifiers, IElementType type) {
        State state = state(builder);
        boolean root = level == 0 && state.sections.isEmpty();
        if (modifiers != _NONE_ && modifiers != _COLLAPSE_ && modifiers != _AND_
                && modifiers != _NOT_ && modifiers != _LEFT_) {
            throw new UnsupportedOperationException("Grammar-Kit section modifiers " + modifiers);
        }
        if (modifiers == _LEFT_ && state.last == null) {
            throw new IllegalStateException("Left section has no preceding rule");
        }
        PsiBuilder.Marker marker = builder.mark();
        if (modifiers == _AND_ || modifiers == _NOT_) state.predicates++;
        state.sections.push(new Section(marker, level, type, root, modifiers, state.last, state.sectionErrorAt));
        state.sectionErrorAt = -1;
        return marker;
    }

    public static void exit_section_(PsiBuilder builder, PsiBuilder.Marker marker, IElementType type, boolean result) {
        exit(builder, SIMPLE_SECTION, marker, type, result, false, null);
    }

    public static void exit_section_(
            PsiBuilder builder, int level, PsiBuilder.Marker marker, boolean result, boolean pinned, Parser recovery) {
        exit_section_(builder, level, marker, null, result, pinned, recovery);
    }

    public static void exit_section_(
            PsiBuilder builder, int level, PsiBuilder.Marker marker, IElementType type,
            boolean result, boolean pinned, Parser recovery) {
        exit(builder, level, marker, type, result, pinned, recovery);
    }

    private static void exit(
            PsiBuilder builder, int level, PsiBuilder.Marker marker, IElementType type,
            boolean result, boolean pinned, Parser recovery) {
        State state = state(builder);
        Section section = state.sections.peek();
        if (section == null || section.marker != marker || section.level != level) {
            throw new IllegalStateException("Parser sections must close in reverse order on the same builder and level");
        }
        if (recovery == TRUE_CONDITION && !section.root) {
            throw new UnsupportedOperationException("Unconditional file recovery requires a root section");
        }
        IElementType nodeType = type != null ? type : section.type;
        if (section.root && nodeType != state.root) {
            throw new IllegalStateException("Parser section does not close with the adapted root type");
        }
        boolean predicate = section.modifiers == _NOT_ || section.modifiers == _AND_;
        boolean rollback = predicate || (!result && !pinned);
        if (rollback) {
            marker.rollbackTo();
            state.last = section.previous;
            if (predicate) state.predicates--;
        } else {
            if (recovery == TRUE_CONDITION) recoverRoot(builder, result, state.sectionErrorAt >= 0);
            else if (!result && state.sectionErrorAt < 0) report_error_(builder, false);
            // A collapsed rule keeps the concrete child and its subtree, not a synthetic leaf.
            boolean collapsed = section.modifiers == _COLLAPSE_ && !section.root
                    && state.last != null && state.last != section.previous
                    && state.last.getStartIndex() == marker.getStartIndex()
                    && state.last.getEndIndex() == builder.rawTokenIndex()
                    && state.sameFamily(state.last.getTokenType(), nodeType);
            if (section.modifiers == _LEFT_ && nodeType != null) {
                marker.drop();
                marker = section.previous.precede();
            }
            if (nodeType == null || collapsed) marker.drop();
            else {
                marker.done(nodeType);
                state.last = marker;
            }
        }
        state.sections.pop();
        // Keep committed child diagnostics in the parent, but discard those rolled back with a branch.
        state.sectionErrorAt = rollback ? section.parentErrorAt : Math.max(section.parentErrorAt, state.sectionErrorAt);
        if (recovery != null && recovery != TRUE_CONDITION && !predicate
                && state.predicates == 0 && !state.recovering) {
            recoverUntil(builder, level, recovery, state);
        }
    }

    private static void recoverUntil(PsiBuilder builder, int level, Parser recovery, State state) {
        state.recovering = true;
        try {
            PsiBuilder.Marker skipped = null;
            while (!builder.eof()) {
                ProgressManager.checkCanceled();
                var previous = state.last;
                int depth = state.sections.size();
                var probe = builder.mark();
                boolean skip = recovery.parse(builder, level + 1);
                if (state.sections.size() != depth) throw new IllegalStateException("Unbalanced recovery rule");
                probe.rollbackTo();
                state.last = previous;
                if (!skip) break;
                if (skipped == null) skipped = builder.mark();
                builder.advanceLexer();
            }
            if (skipped != null) skipped.error("Unexpected input");
        } finally {
            state.recovering = false;
        }
    }

    private static void recoverRoot(PsiBuilder builder, boolean result, boolean errorReported) {
        if (builder.eof()) {
            if (!result && !errorReported) report_error_(builder, false);
            return;
        }
        PsiBuilder.Marker tail = builder.mark();
        while (!builder.eof()) {
            ProgressManager.checkCanceled();
            builder.advanceLexer();
        }
        tail.error(result ? "Unexpected trailing input" : "Expected input");
    }

    private static State state(PsiBuilder builder) {
        State state = builder.getUserData(STATE);
        if (state == null) throw new IllegalStateException("Call adapt_builder_ before entering a parser section");
        return state;
    }

    private static final class State {
        final IElementType root;
        final ArrayDeque<Section> sections = new ArrayDeque<>();
        final TokenSet[] families;
        PsiBuilder.Marker last;
        int predicates;
        int sectionErrorAt = -1;
        int expectedAt = -1;
        String expected;
        boolean recovering;

        State(IElementType root, TokenSet[] extendsSets) {
            this.root = root;
            families = extendsSets == null ? new TokenSet[0] : extendsSets.clone();
            for (var family : families) Objects.requireNonNull(family);
        }

        boolean sameFamily(IElementType first, IElementType second) {
            if (first == second) return true;
            for (var family : families) {
                if (family.contains(first) && family.contains(second)) return true;
            }
            return false;
        }
    }

    private record Section(PsiBuilder.Marker marker, int level, IElementType type, boolean root,
                           int modifiers, PsiBuilder.Marker previous, int parentErrorAt) {}
}
