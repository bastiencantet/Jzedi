package com.intellij.psi.stubs;

import com.intellij.psi.PsiElement;
import com.intellij.psi.tree.IElementType;
import com.intellij.psi.tree.TokenSet;
import com.intellij.util.ArrayFactory;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.function.Predicate;

public abstract class StubBase<T extends PsiElement> extends ObjectStubBase<StubElement<?>>
        implements StubElement<T> {
    private final IElementType type;
    private final List<StubElement<?>> children = new ArrayList<>();
    private T psi;

    protected StubBase(StubElement<?> parent, IStubElementType<?, ?> type) {
        this(parent, (IElementType) type);
    }

    protected StubBase(StubElement<?> parent, IElementType type) {
        super(parent);
        this.type = type;
        if (parent instanceof StubBase<?> base) {
            base.children.add(this);
        } else if (parent != null) {
            throw new IllegalArgumentException("The parent does not own a mutable stub tree");
        }
    }

    @Override public StubElement<?> getParentStub() { return myParent; }
    @Override public IElementType getElementType() { return type; }
    @Override public List<StubElement<?>> getChildrenStubs() { return List.copyOf(children); }
    @Override public IStubElementType<?, ?> getStubType() {
        return type instanceof IStubElementType<?, ?> stubType ? stubType : null;
    }

    @Override public PsiFileStub<?> getContainingFileStub() {
        for (StubElement<?> candidate = this; candidate != null; candidate = candidate.getParentStub()) {
            if (candidate instanceof PsiFileStub<?> file) return file;
        }
        return null;
    }

    @SuppressWarnings("unchecked")
    @Override public synchronized T getPsi() {
        if (psi == null) {
            var stubType = getStubType();
            if (stubType == null) throw new IllegalStateException("No PSI factory for stub " + type);
            psi = (T) Objects.requireNonNull(stubType.createFromStub(this), "Stub PSI factory returned null");
        }
        return psi;
    }

    public synchronized void setPsi(T psi) { this.psi = psi; }

    @SuppressWarnings("unchecked")
    @Override public <P extends PsiElement, S extends StubElement<P>> S findChildStubByType(
            IStubElementType<S, P> type) {
        return (S) findChildStubByElementType(type);
    }

    @Override public <E extends PsiElement> E getParentStubOfType(Class<E> type) {
        for (var candidate = getParentStub(); candidate != null; candidate = candidate.getParentStub()) {
            var element = candidate.getPsi();
            if (type.isInstance(element)) return type.cast(element);
        }
        return null;
    }

    @Override public <E extends PsiElement> E[] getChildrenByType(IElementType type, E[] empty) {
        return getChildrenByType(type, size -> size == 0 ? empty : Arrays.copyOf(empty, size));
    }

    @Override public <E extends PsiElement> E[] getChildrenByType(TokenSet types, E[] empty) {
        return getChildrenByType(types, size -> size == 0 ? empty : Arrays.copyOf(empty, size));
    }

    @Override public <E extends PsiElement> E[] getChildrenByType(IElementType type,
            ArrayFactory<? extends E> factory) {
        return selected(child -> child.getElementType() == type, factory);
    }

    @Override public <E extends PsiElement> E[] getChildrenByType(TokenSet types,
            ArrayFactory<? extends E> factory) {
        return selected(child -> types.contains(child.getElementType()), factory);
    }

    private <E extends PsiElement> E[] selected(Predicate<StubElement<?>> filter,
            ArrayFactory<? extends E> factory) {
        var selected = children.stream().filter(filter).toList();
        return selected.stream().map(StubElement::getPsi).toArray(factory::create);
    }
}
