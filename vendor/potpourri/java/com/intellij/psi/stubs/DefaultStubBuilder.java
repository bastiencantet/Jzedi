package com.intellij.psi.stubs;

import com.intellij.lang.ASTNode;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import com.intellij.psi.StubBuilder;

import java.util.ArrayDeque;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Objects;

public class DefaultStubBuilder implements StubBuilder {
    @Override public StubElement<?> buildStubTree(PsiFile file) {
        Objects.requireNonNull(file);
        return buildStubTreeFor(Objects.requireNonNull(file.getNode()), createStubForFile(file));
    }

    protected StubElement<?> createStubForFile(PsiFile file) { return new PsiFileStubImpl<>(file); }

    private record Pending(PsiElement element, ASTNode parent, StubElement<?> parentStub, boolean directParentStubbed) {}

    protected final StubElement<?> buildStubTreeFor(ASTNode root, StubElement<?> rootStub) {
        var filePsi = Objects.requireNonNull(root.getPsi(), "Tree requires materialized PSI");
        var visited = Collections.newSetFromMap(new IdentityHashMap<PsiElement, Boolean>());
        visited.add(filePsi);
        var pending = new ArrayDeque<Pending>();
        enqueueChildren(pending, filePsi, root, rootStub, true);
        while (!pending.isEmpty()) {
            ProgressManager.checkCanceled();
            var step = pending.pop();
            var element = step.element();
            if (!visited.add(element)) throw new IllegalArgumentException("PSI tree contains a repeated child");
            var child = Objects.requireNonNull(element.getNode(), "Stub traversal requires an AST node");
            if (skipChildProcessingWhenBuildingStubs(step.parent(), child)) continue;
            var parentStub = step.parentStub();
            boolean stubbed = false;
            if (child.getElementType() instanceof IStubElementType<?, ?> type && type.shouldCreateStub(child)) {
                var created = Objects.requireNonNull(type.createFromPsi(element, parentStub));
                if (created.getParentStub() != parentStub || created.getElementType() != type) {
                    throw new IllegalStateException("Stub factory returned a node outside its declared parent and type");
                }
                if (!step.directParentStubbed() && created instanceof ObjectStubBase<?> base) base.markDangling();
                parentStub = created;
                stubbed = true;
            }
            enqueueChildren(pending, element, child, parentStub, stubbed);
        }
        return rootStub;
    }

    private static void enqueueChildren(ArrayDeque<Pending> pending, PsiElement element,
            ASTNode node, StubElement<?> stub, boolean stubbed) {
        var children = element.getChildren();
        for (int i = children.length - 1; i >= 0; i--) {
            pending.push(new Pending(children[i], node, stub, stubbed));
        }
    }

    @Override public boolean skipChildProcessingWhenBuildingStubs(ASTNode parent, ASTNode child) { return false; }
}
