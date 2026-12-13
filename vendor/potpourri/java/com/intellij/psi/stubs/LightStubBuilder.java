package com.intellij.psi.stubs;

import com.intellij.lang.ASTNode;
import com.intellij.lang.FileASTNode;
import com.intellij.lang.LighterAST;
import com.intellij.lang.LighterASTNode;
import com.intellij.lang.TreeBackedLighterAST;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.psi.PsiFile;
import com.intellij.psi.StubBuilder;
import java.util.ArrayDeque;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Objects;

/** Build a stub hierarchy from lightweight tokens without instantiating the corresponding PSI. */
public class LightStubBuilder implements StubBuilder {
    public static final ThreadLocal<LighterAST> FORCED_AST = new ThreadLocal<>();

    @Override public StubElement<?> buildStubTree(PsiFile file) {
        var tree = FORCED_AST.get();
        FORCED_AST.remove();
        Objects.requireNonNull(file);
        if (tree == null) {
            var root = Objects.requireNonNull(file.getNode(), "Stub traversal requires a file node");
            tree = root instanceof FileASTNode ast ? ast.getLighterAST() : new TreeBackedLighterAST(root);
        }
        var stub = Objects.requireNonNull(createStubForFile(file, tree), "Expected a file stub");
        buildStubTree(tree, Objects.requireNonNull(tree.getRoot()), stub);
        return stub;
    }

    protected StubElement<?> createStubForFile(PsiFile file, LighterAST tree) {
        return new PsiFileStubImpl<>(file);
    }

    private record Pending(LighterASTNode parent, LighterASTNode node, StubElement<?> parentStub,
                           boolean directParentStubbed) {}

    protected void buildStubTree(LighterAST tree, LighterASTNode root, StubElement<?> rootStub) {
        var visited = Collections.newSetFromMap(new IdentityHashMap<LighterASTNode, Boolean>());
        var pending = new ArrayDeque<Pending>();
        pending.push(new Pending(null, root, rootStub, true));
        while (!pending.isEmpty()) {
            ProgressManager.checkCanceled();
            var step = pending.pop();
            var node = step.node();
            if (!visited.add(node) || visited.size() > 1_000_000) {
                throw new IllegalArgumentException("Repeated or excessive lightweight nodes in a stub tree");
            }
            if (step.parent() != null && skipNode(tree, step.parent(), node)) continue;
            var parentStub = step.parentStub();
            boolean stubbed = step.parent() == null;
            if (!stubbed && node.getTokenType() instanceof ILightStubElementType<?, ?> type
                    && type.shouldCreateStub(tree, node, parentStub)) {
                var created = Objects.requireNonNull(type.createStub(tree, node, parentStub));
                if (created.getParentStub() != parentStub || created.getElementType() != type) {
                    throw new IllegalStateException("Light stub factory returned an unexpected parent or type");
                }
                if (!step.directParentStubbed() && created instanceof ObjectStubBase<?> base) {
                    base.markDangling();
                }
                parentStub = created;
                stubbed = true;
            }
            var children = tree.getChildren(node);
            if (children.size() > 65_536 || pending.size() + children.size() > 1_000_000) {
                throw new IllegalArgumentException("Excessive lightweight child count");
            }
            for (int i = children.size() - 1; i >= 0; i--) {
                pending.push(new Pending(node, Objects.requireNonNull(children.get(i)), parentStub, stubbed));
            }
        }
    }

    private boolean skipNode(LighterAST tree, LighterASTNode parent, LighterASTNode child) {
        if (tree instanceof TreeBackedLighterAST ast) {
            return skipChildProcessingWhenBuildingStubs(ast.unwrap(parent), ast.unwrap(child));
        }
        return skipChildProcessingWhenBuildingStubs(tree, parent, child);
    }

    @Override public boolean skipChildProcessingWhenBuildingStubs(ASTNode parent, ASTNode child) {
        return false;
    }

    protected boolean skipChildProcessingWhenBuildingStubs(LighterAST tree, LighterASTNode parent, LighterASTNode child) {
        return false;
    }
}
