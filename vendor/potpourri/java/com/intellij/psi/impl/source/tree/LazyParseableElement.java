package com.intellij.psi.impl.source.tree;

import com.intellij.lang.ASTNode;
import com.intellij.psi.PsiElement;
import com.intellij.psi.tree.IElementType;
import com.intellij.psi.tree.ILazyParseableElementTypeBase;
import java.util.function.Supplier;

/** A collapsed syntax node holds an immutable snapshot until a live PSI context can parse it. */
public class LazyParseableElement extends CompositeElement {
    private final boolean hasSource;
    private boolean parsed;
    private boolean parsing;
    private ASTNode firstChild;

    public LazyParseableElement(IElementType type, CharSequence text) {
        super(type, text == null ? "" : text.toString());
        hasSource = text != null;
        parsed = !hasSource;
    }

    public synchronized boolean isParsed() { return parsed || isAttachedToParse(); }

    @Override public PsiElement getPsi() { return isAttachedToParse() ? super.getPsi() : null; }

    @Override public synchronized ASTNode getFirstChildNode() {
        if (isAttachedToParse()) return super.getFirstChildNode();
        if (parsed) {
            if (hasSource) requireLivePsi();
            return firstChild;
        }
        if (!(getElementType() instanceof ILazyParseableElementTypeBase type)) {
            throw new IllegalStateException("Collapsed syntax node has no lazy element type");
        }
        firstChild = parseWithLivePsi(() -> type.parseContents(this));
        parsed = true;
        return firstChild;
    }

    @Override public ASTNode getLastChildNode() {
        if (isAttachedToParse()) return super.getLastChildNode();
        ASTNode last = null;
        int count = 0;
        for (var child = getFirstChildNode(); child != null; child = child.getTreeNext()) {
            if (++count > 65_536) throw new IllegalStateException("Invalid child list from file parser");
            last = child;
        }
        return last;
    }

    protected final synchronized <T> T parseWithLivePsi(Supplier<T> parser) {
        if (parsing) throw new IllegalStateException("Recursive parsing of the same syntax node");
        requireLivePsi();
        parsing = true;
        try {
            var result = parser.get();
            requireLivePsi();
            return result;
        } finally {
            parsing = false;
        }
    }

    private void requireLivePsi() {
        var psi = getPsi();
        if (psi == null || !psi.isValid()) {
            throw new IllegalStateException("Collapsed syntax node has no live PSI context");
        }
    }
}
