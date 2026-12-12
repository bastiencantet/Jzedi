package com.intellij.psi.stubs;

import com.intellij.openapi.progress.ProgressManager;
import com.intellij.psi.PsiElement;
import com.intellij.psi.impl.source.StubbedSpine;
import com.intellij.psi.tree.IElementType;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Objects;

/** A read-only spine over an explicitly supplied stub root. */
public class StubTree {
    private static final int MAX_STUBS = 1_048_576;
    private final PsiFileStub<?> root;
    private final StubbedSpine spine;

    public StubTree(PsiFileStub<?> root) {
        this.root = Objects.requireNonNull(root);
        spine = new Spine(enumerate(root));
    }

    private static List<StubElement<?>> enumerate(PsiFileStub<?> root) {
        var ordered = new ArrayList<StubElement<?>>();
        var visited = Collections.newSetFromMap(new IdentityHashMap<StubElement<?>, Boolean>());
        var pending = new ArrayDeque<StubElement<?>>();
        pending.push(root);
        while (!pending.isEmpty()) {
            ProgressManager.checkCanceled();
            var stub = pending.pop();
            if (ordered.size() == MAX_STUBS || !visited.add(stub)) {
                throw new IllegalArgumentException("Stub tree exceeds its limit or contains a repeated node");
            }
            ordered.add(stub);
            var children = stub.getChildrenStubs();
            if (children.size() > MAX_STUBS - ordered.size() - pending.size()) {
                throw new IllegalArgumentException("Stub tree exceeds its limit");
            }
            for (int i = children.size() - 1; i >= 0; i--) {
                pending.push(children.get(i));
            }
        }
        return List.copyOf(ordered);
    }

    public PsiFileStub<?> getRoot() { return root; }
    public StubbedSpine getSpine() { return spine; }

    private record Spine(List<StubElement<?>> elements) implements StubbedSpine {
        @Override public int getStubCount() { return elements.size(); }
        @Override public PsiElement getStubPsi(int index) { return elements.get(index).getPsi(); }
        @Override public IElementType getStubType(int index) { return elements.get(index).getElementType(); }
    }
}
