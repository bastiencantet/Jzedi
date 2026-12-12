package com.intellij.lang.parser;

import com.intellij.lang.PsiBuilder;
import com.intellij.lang.PsiParser;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.util.Key;
import com.intellij.psi.tree.IElementType;
import com.intellij.psi.tree.TokenSet;

import java.util.ArrayDeque;
import java.util.Objects;

/** Grammar-Kit operations for token rules, ordinary sections and file-root recovery. */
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

    public static PsiBuilder adapt_builder_(IElementType root, PsiBuilder builder, PsiParser parser) {
        return adapt_builder_(root, builder, parser, null);
    }

    public static PsiBuilder adapt_builder_(IElementType root, PsiBuilder builder, PsiParser parser, TokenSet[] extendsSets) {
        Objects.requireNonNull(parser);
        if (extendsSets != null && extendsSets.length != 0) {
            throw new UnsupportedOperationException("Grammar-Kit type inheritance sets");
        }
        State previous = builder.getUserData(STATE);
        if (previous != null && !previous.sections.isEmpty()) {
            throw new IllegalStateException("Cannot adapt a builder with open parser sections");
        }
        builder.putUserData(STATE, new State(Objects.requireNonNull(root)));
        return builder;
    }

    public static int current_position_(PsiBuilder builder) {
        return builder.rawTokenIndex();
    }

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

    public static boolean consumeToken(PsiBuilder builder, IElementType type) {
        if (!nextTokenIs(builder, type)) return false;
        builder.advanceLexer();
        return true;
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
        if (modifiers != _NONE_ && !(root && modifiers == _COLLAPSE_)) {
            throw new UnsupportedOperationException("Grammar-Kit section modifiers " + modifiers);
        }
        PsiBuilder.Marker marker = builder.mark();
        state.sections.push(new Section(marker, level, type, root));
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
        if (recovery != null && !(section.root && recovery == TRUE_CONDITION)) {
            throw new UnsupportedOperationException("Only unconditional recovery to the end of the file is supported");
        }
        IElementType nodeType = type != null ? type : section.type;
        if (section.root && nodeType != state.root) {
            throw new IllegalStateException("Parser section does not close with the adapted root type");
        }
        if (!result && !pinned) {
            marker.rollbackTo();
        } else {
            if (recovery != null) recoverRoot(builder, result);
            else if (!result) builder.error("Expected input after pinned rule");
            // Marker.collapse creates a leaf. Preserve the root and every generated child.
            if (nodeType == null) marker.drop();
            else marker.done(nodeType);
        }
        state.sections.pop();
    }

    private static void recoverRoot(PsiBuilder builder, boolean result) {
        if (builder.eof()) {
            if (!result) builder.error("Expected input");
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

        State(IElementType root) {
            this.root = root;
        }
    }

    private record Section(PsiBuilder.Marker marker, int level, IElementType type, boolean root) {}
}
