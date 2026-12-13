package com.intellij.lang;

import com.intellij.openapi.util.Ref;
import com.intellij.psi.impl.source.CharTableImpl;
import com.intellij.psi.tree.IElementType;
import com.intellij.util.diff.FlyweightCapableTreeStructure;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Objects;

/** A lightweight view over AST links. Traversal never calls the plugin's PSI element factory. */
public class TreeBackedLighterAST extends LighterAST implements FlyweightCapableTreeStructure<LighterASTNode> {
    private final ASTNode root;
    private final IdentityHashMap<ASTNode, LighterASTNode> nodes = new IdentityHashMap<>();
    private final IdentityHashMap<ASTNode, ASTNode> parents = new IdentityHashMap<>();

    public TreeBackedLighterAST(FileASTNode root) {
        this((ASTNode) root);
    }

    public TreeBackedLighterAST(ASTNode root) {
        super(root instanceof FileASTNode file ? file.getCharTable() : new CharTableImpl());
        this.root = Objects.requireNonNull(root);
    }

    private static class Node implements LighterASTNode {
        final ASTNode delegate;
        Node(ASTNode delegate) { this.delegate = delegate; }
        @Override public IElementType getTokenType() { return delegate.getElementType(); }
        @Override public int getStartOffset() { return delegate.getStartOffset(); }
        @Override public int getEndOffset() { return Math.addExact(getStartOffset(), delegate.getTextLength()); }
        @Override public String toString() { return getTokenType().toString(); }
    }

    private static final class Token extends Node implements LighterASTTokenNode {
        Token(ASTNode node) { super(node); }
        @Override public CharSequence getText() { return delegate.getChars(); }
    }

    public static LighterASTNode wrap(ASTNode node) {
        return !(node instanceof FileASTNode) && node.getFirstChildNode() == null
                ? new Token(node) : new Node(node);
    }

    public ASTNode unwrap(LighterASTNode node) {
        if (node instanceof Node view) return view.delegate;
        throw new IllegalArgumentException("Expected an AST-backed node");
    }

    @Override public LighterASTNode getRoot() {
        return nodes.computeIfAbsent(root, Node::new);
    }

    @Override public LighterASTNode getParent(LighterASTNode node) {
        var current = unwrap(node);
        if (current == root) return null;
        var parent = parents.get(current);
        if (parent == null) parent = current.getTreeParent();
        if (parent == null) return null;
        return parent == root ? getRoot() : nodes.computeIfAbsent(parent, TreeBackedLighterAST::wrap);
    }

    @Override public List<LighterASTNode> getChildren(LighterASTNode node) {
        var parent = unwrap(node);
        var child = parent.getFirstChildNode();
        if (child == null) return List.of();
        var children = new ArrayList<LighterASTNode>();
        var seen = Collections.newSetFromMap(new IdentityHashMap<ASTNode, Boolean>());
        for (; child != null; child = child.getTreeNext()) {
            if (child == root || child == parent || !seen.add(child) || children.size() >= 65_536) {
                throw new IllegalArgumentException("Invalid child chain in a lightweight tree");
            }
            // A builder may attach children to the original PSI file before publishing its new root.
            var previous = parents.putIfAbsent(child, parent);
            if (previous != null && previous != parent) {
                throw new IllegalArgumentException("An AST node belongs to two different parents");
            }
            children.add(nodes.computeIfAbsent(child, TreeBackedLighterAST::wrap));
        }
        return List.copyOf(children);
    }

    @Override public int getChildren(LighterASTNode node, Ref<LighterASTNode[]> into) {
        var children = getChildren(node);
        into.set(children.toArray(LighterASTNode.EMPTY_ARRAY));
        return children.size();
    }

    @Override public void disposeChildren(LighterASTNode[] nodes, int count) {
        // Arrays are owned by the caller, not pooled.
    }

    @Override public CharSequence toString(LighterASTNode node) { return unwrap(node).getChars(); }
    @Override public int getStartOffset(LighterASTNode node) { return node.getStartOffset(); }
    @Override public int getEndOffset(LighterASTNode node) { return node.getEndOffset(); }
}
