package com.intellij.lang;

import com.intellij.extapi.psi.ASTWrapperPsiElement;
import com.intellij.lexer.Lexer;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.TextRange;
import com.intellij.openapi.util.UserDataHolderBase;
import com.intellij.psi.PsiComment;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiErrorElement;
import com.intellij.psi.PsiWhiteSpace;
import com.intellij.psi.TokenType;
import com.intellij.psi.tree.IElementType;
import com.intellij.psi.tree.TokenSet;
import java.util.ArrayList;
import java.util.Objects;

/** Lossless raw tokens, a cursor over significant tokens, and a stack of speculative ranges. */
final class TokenTreeBuilder extends UserDataHolderBase implements PsiBuilder {
    private static final int MAX_TOKENS = 131_072;
    private static final int MAX_MARKERS = 512;
    private final Project project;
    private final ASTNode original;
    private final Source source;
    private final ArrayList<Token> tokens = new ArrayList<>();
    private final ArrayList<Remap> remaps = new ArrayList<>();
    private final ArrayList<Range> markers = new ArrayList<>();
    private final ArrayList<Node> pending = new ArrayList<>();
    private int index;
    private int operations;
    private Node result;

    private record Token(IElementType type, int start, int end) {}
    private record Remap(int index, Token token) {}
    private record Source(String text, int base, ParserDefinition definition, TokenSet whitespace,
                          TokenSet comments, ASTFactory.Registry factories) {}

    TokenTreeBuilder(Project project, ASTNode original, ParserDefinition definition, Lexer lexer, CharSequence input) {
        this.project = project;
        this.original = original;
        if (input.length() > 1_048_576) throw new IllegalArgumentException("The syntax input is too large");
        source = new Source(input.toString(), original == null ? 0 : original.getStartOffset(), definition,
                definition.getWhitespaceTokens(), definition.getCommentTokens(), new ASTFactory.Registry());
        Objects.requireNonNull(lexer).start(source.text);
        int start = 0;
        while (lexer.getTokenType() != null) {
            ProgressManager.checkCanceled();
            int end = lexer.getTokenEnd();
            if (tokens.size() >= MAX_TOKENS || lexer.getTokenStart() != start
                    || end <= start || end > source.text.length())
                throw new IllegalArgumentException("Lexer returned an invalid token range at " + start);
            tokens.add(new Token(lexer.getTokenType(), start, end));
            start = end;
            lexer.advance();
        }
        if (start != source.text.length()) throw new IllegalArgumentException("Lexer skipped the end of the document");
    }

    private void changing() {
        if (result != null) throw new IllegalStateException("Tree has already been published");
        if (++operations > 4_194_304) throw new IllegalStateException("Parser exceeded its operation limit");
        if ((operations & 255) == 0) ProgressManager.checkCanceled();
    }

    private int offset(int at) { return at == tokens.size() ? source.text.length() : tokens.get(at).start; }

    @Override public Project getProject() { return project; }
    @Override public CharSequence getOriginalText() { return source.text; }
    @Override public int rawTokenIndex() { return index; }
    @Override public int rawTokenTypeStart(int steps) {
        long at = (long) index + steps;
        return at < 0 ? -1 : at >= tokens.size() ? source.text.length() : tokens.get((int) at).start;
    }
    @Override public IElementType rawLookup(int steps) {
        long at = (long) index + steps;
        return at < 0 || at >= tokens.size() ? null : tokens.get((int) at).type;
    }
    @Override public boolean isWhitespaceOrComment(IElementType type) {
        return source.whitespace.contains(type) || source.comments.contains(type);
    }

    private void emit() {
        changing();
        var token = tokens.get(index++);
        pending.add(new Node(source, token.type, token.start, token.end, true, null));
    }
    private void skip() {
        while (index < tokens.size() && isWhitespaceOrComment(tokens.get(index).type)) emit();
    }

    @Override public IElementType getTokenType() { skip(); return rawLookup(0); }
    @Override public void remapCurrentToken(IElementType type) {
        Objects.requireNonNull(type);
        changing();
        if (eof()) throw new IllegalStateException("Cannot remap a token at end of input");
        Token original = tokens.get(index);
        if (original.type == type) return;
        if (!markers.isEmpty()) {
            if (remaps.size() >= MAX_TOKENS) throw new IllegalStateException("Too many speculative token remaps");
            remaps.add(new Remap(index, original));
        }
        tokens.set(index, new Token(type, original.start, original.end));
    }
    @Override public boolean eof() { return getTokenType() == null; }
    @Override public int getCurrentOffset() { skip(); return offset(index); }
    @Override public String getTokenText() {
        if (eof()) return null;
        var token = tokens.get(index);
        return source.text.substring(token.start, token.end);
    }
    @Override public void advanceLexer() {
        if (eof()) throw new IllegalStateException("Cannot advance past the last token");
        emit();
    }
    @Override public IElementType lookAhead(int steps) {
        if (steps < 0) throw new IllegalArgumentException("Expected a non-negative lookahead");
        skip();
        for (int i = index; i < tokens.size(); ++i) {
            var type = tokens.get(i).type;
            if (!isWhitespaceOrComment(type) && steps-- == 0) return type;
        }
        return null;
    }

    @Override public PsiBuilder.Marker mark() {
        changing();
        if (markers.size() >= MAX_MARKERS) throw new IllegalStateException("Too many nested syntax markers");
        if (!markers.isEmpty()) skip();
        boolean includePrefix = markers.isEmpty() && pending.stream().allMatch(node -> isWhitespaceOrComment(node.type));
        var range = new Range(includePrefix ? 0 : index, includePrefix ? 0 : pending.size());
        markers.add(range);
        return range;
    }

    @Override public void error(String message) { mark().error(message); }

    @Override public ASTNode getTreeBuilt() {
        if (result != null) return result;
        if (!markers.isEmpty() || index != tokens.size() || pending.size() != 1)
            throw new IllegalStateException("Expected one completed syntax root covering the document");
        var root = pending.get(0);
        if (root.start != 0 || root.end != source.text.length())
            throw new IllegalStateException("Incomplete syntax root");
        if (original != null) {
            if (root.type != original.getElementType())
                throw new IllegalStateException("The parser replaced the root element type");
            root.psi = original.getPsi();
            for (var child = root.first; child != null; child = child.next) child.parent = original;
        }
        result = root;
        return root;
    }

    private final class Range implements PsiBuilder.Marker {
        int begin;
        int output;
        WhitespacesAndCommentsBinder leftBinder, rightBinder;
        int remapStart = remaps.size();
        int end = -1;
        Node node;
        boolean collapsed;

        Range(int begin, int output) { this.begin = begin; this.output = output; }

        private int active() {
            changing();
            int depth = markers.lastIndexOf(this);
            if (depth < 0) throw new IllegalStateException("Marker has already been closed");
            return depth;
        }

        @Override public int getStartIndex() { return begin; }
        @Override public int getEndIndex() { return end; }
        @Override public int getStartOffset() { return offset(begin); }
        @Override public int getEndOffset() { return offset(end < 0 ? index : end); }
        @Override public boolean isCollapsed() { return collapsed; }
        @Override public String getErrorMessage() { return node == null ? null : node.error; }
        @Override public IElementType getTokenType() { return node == null ? null : node.type; }
        @Override public void setCustomEdgeTokenBinders(WhitespacesAndCommentsBinder left,
                                                        WhitespacesAndCommentsBinder right) {
            active();
            if (left != null) leftBinder = left;
            if (right != null) rightBinder = right;
        }

        private int triviaBefore(int limit, int lowerBound, int tokenEnd) {
            int cursor = limit;
            while (cursor > lowerBound) {
                var previous = pending.get(cursor - 1);
                if (!previous.leaf || !isWhitespaceOrComment(previous.type)) break;
                int raw = tokenEnd - (limit - cursor) - 1;
                if (raw < 0 || tokens.get(raw).type != previous.type
                        || tokens.get(raw).start != previous.start || tokens.get(raw).end != previous.end) break;
                changing();
                cursor--;
            }
            return cursor;
        }

        private int edge(WhitespacesAndCommentsBinder binder, int start, int limit, boolean atStreamEdge) {
            if (start == limit) return start;
            var trivia = java.util.List.copyOf(pending.subList(start, limit));
            int before = operations;
            int position = binder.getEdgePosition(
                    trivia.stream().map(item -> item.type).toList(), atStreamEdge,
                    i -> trivia.get(i).originalText());
            if (operations != before) throw new IllegalStateException("A whitespace binder changed the tree");
            if (position < 0 || position > trivia.size())
                throw new IllegalArgumentException("Invalid whitespace binding position: " + position);
            return start + position;
        }

        @Override public PsiBuilder.Marker precede() {
            changing();
            if (markers.size() >= MAX_MARKERS) throw new IllegalStateException("Too many nested syntax markers");
            var before = new Range(begin, output);
            before.remapStart = remapStart;
            if (node == null) {
                markers.add(active(), before);
            } else {
                if (output >= pending.size() || pending.get(output) != node
                        || (!markers.isEmpty() && markers.get(markers.size() - 1).output > output))
                    throw new IllegalStateException("The completed range is no longer in the active scope");
                markers.add(before);
            }
            return before;
        }

        @Override public void rollbackTo() {
            int depth = active();
            markers.subList(depth, markers.size()).clear();
            pending.subList(output, pending.size()).clear();
            while (remaps.size() > remapStart) {
                var previous = remaps.remove(remaps.size() - 1);
                tokens.set(previous.index, previous.token);
            }
            index = begin;
            end = begin;
        }

        @Override public void drop() {
            markers.remove(active());
            end = index;
        }

        @Override public void done(IElementType type) { finish(type, false, null); }
        @Override public void collapse(IElementType type) { finish(type, true, null); }
        @Override public void error(String message) { finish(TokenType.ERROR_ELEMENT, false, Objects.requireNonNull(message)); }

        private void finish(IElementType type, boolean collapse, String message) {
            int depth = active();
            if (depth != markers.size() - 1) throw new IllegalStateException("Unclosed child marker");
            if (depth == 0 || rightBinder != null) skip();
            int from = output;
            int until = pending.size();
            // Only raw trivia that is still in the parent can move across an edge.
            // Do not change the lexer's position or detach another completed node.
            if (depth > 0 && leftBinder != null) {
                int start = triviaBefore(output, markers.get(depth - 1).output, begin);
                from = edge(leftBinder, start, output, begin == output - start);
            }
            if (depth > 0) {
                int start = triviaBefore(until, output, index);
                until = rightBinder == null ? start : edge(rightBinder, start, until, index == tokens.size());
            }
            begin -= output - from;
            output = from;
            end = index - (pending.size() - until);
            collapsed = collapse;
            node = new Node(source, Objects.requireNonNull(type), offset(begin), offset(end), collapse, message);
            if (!collapse) {
                if (until - output > 65_536) throw new IllegalStateException("Too many children in one node");
                for (int i = output; i < until; ++i) node.append(pending.get(i));
            }
            pending.subList(output, until).clear();
            pending.add(output, node);
            markers.remove(depth);
        }
    }

    static final class Node implements ASTNode {
        final Source source;
        final IElementType type;
        final int start, end;
        final boolean leaf;
        final String error;
        ASTNode parent;
        Node first, last, previous, next;
        PsiElement psi;
        boolean creating;
        ASTNode exposed;
        boolean creatingNode;

        Node(Source source, IElementType type, int start, int end, boolean leaf, String error) {
            this.source = source;
            this.type = type;
            this.start = start;
            this.end = end;
            this.leaf = leaf;
            this.error = error;
        }

        Node copyForEdit() { return new Node(source, type, start, end, leaf, error); }
        String originalText() { return source.text.substring(start, end); }

        void append(Node child) {
            if (child.parent != null) throw new IllegalStateException("Syntax node already has a parent");
            child.parent = this;
            child.previous = last;
            if (last == null) first = child;
            else last.next = child;
            last = child;
        }

        // Defer extension code until the parser has committed the range. Speculative and rolled-back
        // markers must never publish a factory node or retain a second view of a sibling chain.
        private synchronized ASTNode exposed() {
            if (exposed != null) return exposed;
            if (parent == null || error != null || source.whitespace.contains(type) || source.comments.contains(type)) {
                return exposed = this;
            }
            if (creatingNode) throw new IllegalStateException("Recursive creation of the same AST node");
            creatingNode = true;
            try {
                var custom = source.factories.create(this, leaf);
                if (custom == null) return exposed = this;
                psi = custom;
                return exposed = custom;
            } finally {
                creatingNode = false;
            }
        }

        private static ASTNode exposed(ASTNode node) {
            return node instanceof Node raw ? raw.exposed() : node;
        }

        @Override public IElementType getElementType() { return type; }
        @Override public ASTNode getTreeParent() {
            var link = LightTreeEdit.link(this);
            return exposed(link == null ? parent : link.parent());
        }
        @Override public ASTNode getFirstChildNode() { return exposed(LightTreeEdit.firstChild(this, first)); }
        @Override public ASTNode getLastChildNode() {
            var link = LightTreeEdit.link(this);
            return exposed(link == null ? last : link.last());
        }
        @Override public ASTNode getTreeNext() {
            var link = LightTreeEdit.link(this);
            return exposed(link == null ? next : link.next());
        }
        @Override public ASTNode getTreePrev() {
            var link = LightTreeEdit.link(this);
            return exposed(link == null ? previous : link.previous());
        }
        @Override public int getTextLength() {
            var link = LightTreeEdit.link(this);
            return link == null ? end - start : link.length();
        }
        @Override public int getStartOffset() {
            var link = LightTreeEdit.link(this);
            return link == null ? source.base + start : link.start();
        }
        @Override public TextRange getTextRange() { return TextRange.from(getStartOffset(), getTextLength()); }
        @Override public String getText() {
            var link = LightTreeEdit.link(this);
            return link == null ? originalText() : link.text();
        }

        @Override public synchronized PsiElement getPsi() {
            if (exposed() != this) return psi;
            if (psi != null) return psi;
            if (creating) throw new IllegalStateException("Recursive creation of the same PSI element");
            creating = true;
            try {
                var value = createPsi();
                if (value == null || value.getNode() != this)
                    throw new IllegalStateException("Element factory returned PSI for a different syntax node");
                return psi = value;
            } finally {
                creating = false;
            }
        }

        private PsiElement createPsi() {
            if (error != null) return new SyntaxError(this);
            if (getTreeParent() == null) return new ASTWrapperPsiElement(this);
            if (!leaf) return source.definition.createElement(this);
            if (source.whitespace.contains(type)) return new Space(this);
            if (source.comments.contains(type)) return new Comment(this);
            return new ASTWrapperPsiElement(this);
        }
    }

    private static final class Space extends ASTWrapperPsiElement implements PsiWhiteSpace {
        Space(Node node) { super(node); }
    }
    private static final class Comment extends ASTWrapperPsiElement implements PsiComment {
        Comment(Node node) { super(node); }
        @Override public IElementType getTokenType() { return getNode().getElementType(); }
    }
    private static final class SyntaxError extends ASTWrapperPsiElement implements PsiErrorElement {
        SyntaxError(Node node) { super(node); }
        @Override public String getErrorDescription() { return ((Node) getNode()).error; }
    }
}
