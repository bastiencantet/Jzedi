package com.intellij.extapi.psi;

import com.intellij.lang.ASTNode;
import com.intellij.lang.Language;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiInvalidElementAccessException;
import com.intellij.psi.stubs.IStubElementType;
import com.intellij.psi.stubs.ObjectStubBase;
import com.intellij.psi.stubs.StubElement;
import com.intellij.psi.tree.IElementType;

public class StubBasedPsiElementBase<S extends StubElement<?>> extends ASTDelegatePsiElement {
    private record Backing<S extends StubElement<?>>(S stub, ASTNode node) {}

    private final IElementType type;
    private volatile Backing<S> backing;

    public StubBasedPsiElementBase(S stub, IStubElementType<?, ?> type) {
        this(stub, (IElementType) type);
    }

    public StubBasedPsiElementBase(S stub, IElementType type) {
        this(stub, type, null);
    }

    public StubBasedPsiElementBase(ASTNode node) {
        this(null, null, node);
    }

    public StubBasedPsiElementBase(S stub, IElementType type, ASTNode node) {
        if (stub != null && type != null && node == null) {
            this.type = type;
        } else if (stub == null && type == null && node != null) {
            this.type = node.getElementType();
        } else {
            throw new IllegalArgumentException("Expected a stub and type or an AST node");
        }
        backing = new Backing<>(stub, node);
    }

    @Override public ASTNode getNode() {
        var current = backing;
        if (current.node() != null) return current.node();
        var file = stubFile(current.stub());
        if (file == null || !file.isValid()) throw new PsiInvalidElementAccessException(this);
        throw new UnsupportedOperationException("The stub has no bound AST node");
    }

    public final void setNode(ASTNode node) {
        if (node == null || node.getElementType() != type)
            throw new IllegalArgumentException("Expected an AST node with the same element type");
        backing = new Backing<>(null, node);
    }

    public IStubElementType<?, ?> getElementType() { return (IStubElementType<?, ?>) type; }

    protected final IElementType getElementTypeImpl() { return type; }

    @Override public Language getLanguage() { return type.getLanguage(); }

    public S getStub() {
        ProgressManager.checkCanceled();
        return backing.stub();
    }

    public final S getGreenStub() {
        ProgressManager.checkCanceled();
        return backing.stub();
    }

    @Override public PsiFile getContainingFile() {
        var stub = backing.stub();
        if (stub == null) return super.getContainingFile();
        var file = stubFile(stub);
        if (file == null) throw new PsiInvalidElementAccessException(this);
        return file;
    }

    @Override public boolean isValid() {
        ProgressManager.checkCanceled();
        var stub = backing.stub();
        if (stub == null) return super.isValid();
        var file = stubFile(stub);
        return file != null && file.isValid();
    }

    @Override public PsiElement getParent() {
        var stub = getGreenStub();
        if (stub == null || stub instanceof ObjectStubBase<?> base && base.isDangling()) {
            return super.getParent();
        }
        return stubParent(stub);
    }

    protected final PsiElement getParentByStub() {
        var stub = getStub();
        return stub == null ? super.getParent() : stubParent(stub);
    }

    private static PsiFile stubFile(StubElement<?> stub) {
        var fileStub = stub.getContainingFileStub();
        return fileStub == null ? null : fileStub.getPsi();
    }

    private static PsiElement stubParent(StubElement<?> stub) {
        var parent = stub.getParentStub();
        return parent == null ? null : parent.getPsi();
    }
}
