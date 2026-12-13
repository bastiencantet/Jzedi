package com.intellij.psi.impl.source;

import com.intellij.lang.ASTNode;
import com.intellij.lang.FCTSBackedLighterAST;
import com.intellij.lang.FileASTNode;
import com.intellij.lang.LighterAST;
import com.intellij.lang.LightTreeEdit;
import com.intellij.lang.TreeBackedLighterAST;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.TextRange;
import com.intellij.openapi.util.UserDataHolderBase;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.FileViewProvider;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiManager;
import com.intellij.psi.impl.PsiFileEx;
import com.intellij.psi.impl.source.tree.FileElement;
import com.intellij.psi.stubs.StubTree;
import com.intellij.psi.tree.IElementType;
import com.intellij.psi.tree.ILazyParseableElementType;
import com.intellij.psi.tree.ILightStubFileElementType;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.Objects;

/** A PSI file over one provider revision. Only open light tabs participate in PSI write actions. */
public abstract class PsiFileImpl extends UserDataHolderBase implements PsiFileEx, PsiFileWithStubSupport {
    private final FileViewProvider provider;
    private final String text;
    private final long stamp;
    private Root root;
    private IElementType fileType;
    private ILazyParseableElementType contentType;
    private boolean parsing;
    private boolean parsed;
    private volatile boolean invalidated;
    private ASTNode firstChild;

    protected PsiFileImpl(FileViewProvider provider) {
        this.provider = Objects.requireNonNull(provider);
        stamp = provider.getModificationStamp();
        text = provider.getContents().toString();
        if (stamp != provider.getModificationStamp()) throw new IllegalStateException("The view changed during PSI creation");
    }

    protected void init(IElementType fileType, IElementType contentType) {
        this.fileType = Objects.requireNonNull(fileType);
        if (!(contentType instanceof ILazyParseableElementType lazy)) {
            throw new UnsupportedOperationException("Expected a lazy file content type");
        }
        this.contentType = lazy;
        if (root == null) root = new Root(fileType);
    }

    @Override public FileViewProvider getViewProvider() { return provider; }
    @Override public final PsiManager getManager() { return provider.getManager(); }
    @Override public final Project getProject() { return getManager().getProject(); }
    @Override public VirtualFile getVirtualFile() { return provider.getVirtualFile(); }
    @Override public String getName() { return getVirtualFile().getName(); }
    @Override public boolean isPhysical() { return provider.isPhysical(); }
    @Override public long getModificationStamp() { return stamp; }
    @Override public boolean isValid() {
        if (invalidated) return false;
        var project = getProject();
        var file = getVirtualFile();
        if (project.isDisposed() || !file.isValid()) return false;
        try { return provider.getModificationStamp() == stamp; }
        catch (IllegalStateException stale) { return false; }
    }
    @Override public synchronized boolean isContentsLoaded() { return parsed && isValid(); }

    @Override public synchronized void onContentReload() {
        if (parsing) throw new IllegalStateException("Cannot reload a PSI view during parsing");
        if (!isValid()) {
            markInvalidated();
            return;
        }
        // An unchanged provider revision may reparse its immutable snapshot lazily.
        firstChild = null;
        parsed = false;
    }

    @Override public final synchronized void markInvalidated() {
        if (invalidated) return;
        invalidated = true;
        firstChild = null;
        parsed = false;
    }

    // These snapshots have no indexed stub cache. They use the declared parser's AST.
    @Override public StubTree getStubTree() { return null; }

    @Override public boolean isWritable() {
        return com.intellij.psi.PsiDocumentManager.writableLightDocument(this) != null;
    }
    @Override public String getText() { return LightTreeEdit.rootText(root, text); }
    @Override public int getTextLength() { return getText().length(); }
    @Override public TextRange getTextRange() { return new TextRange(0, getTextLength()); }
    @Override public int getTextOffset() { return 0; }
    @Override public PsiFile getContainingFile() { return this; }
    @Override public PsiElement getParent() { return null; }
    @Override public PsiElement getNextSibling() { return null; }
    @Override public PsiElement getPrevSibling() { return null; }
    @Override public void delete() { throw new UnsupportedOperationException("The PSI view is read only"); }
    public FileElement getTreeElement() { return root; }
    @Override public ASTNode getNode() { return root; }
    @Override public PsiElement getFirstChild() {
        var node = parsedFirstChild();
        return node == null ? null : node.getPsi();
    }
    @Override public PsiElement getLastChild() {
        var children = getChildren();
        return children.length == 0 ? null : children[children.length - 1];
    }
    @Override public PsiElement[] getChildren() {
        var children = new ArrayList<PsiElement>();
        var visited = new IdentityHashMap<ASTNode, Boolean>();
        for (var node = parsedFirstChild(); node != null; node = node.getTreeNext()) {
            if (visited.put(node, true) != null || children.size() >= 65_536) {
                throw new IllegalStateException("Invalid child list from file parser");
            }
            children.add(Objects.requireNonNull(node.getPsi(), "Parsed node has no PSI"));
        }
        return children.toArray(PsiElement[]::new);
    }
    @Override public PsiElement findElementAt(int offset) {
        if (offset < 0 || offset >= getTextLength()) return null;
        for (var child : getChildren()) {
            if (child.getTextRange().containsOffset(offset)) return child.findElementAt(offset - child.getTextOffset());
        }
        return null;
    }

    private synchronized ASTNode parsedFirstChild() {
        if (!isValid()) throw new IllegalStateException("The PSI view is stale");
        if (parsed) return LightTreeEdit.firstChild(root, firstChild);
        if (parsing) throw new IllegalStateException("Recursive parsing of the same PSI file");
        parsing = true;
        try {
            var child = contentType.parseContents(root);
            if (!isValid()) throw new IllegalStateException("The view changed during parsing");
            firstChild = child;
            parsed = true;
            return child;
        } finally {
            parsing = false;
        }
    }

    private synchronized LighterAST lightTree(FileASTNode node) {
        if (!isValid()) throw new IllegalStateException("The PSI view is stale");
        if (parsing) throw new IllegalStateException("Recursive parsing of the same PSI file");
        if (parsed || !(contentType instanceof ILightStubFileElementType<?> light)) {
            return new TreeBackedLighterAST(node);
        }
        parsing = true;
        try {
            var tree = light.parseContentsLight(node);
            if (!isValid()) throw new IllegalStateException("The view changed during lightweight parsing");
            return new FCTSBackedLighterAST(node.getCharTable(), tree);
        } finally {
            parsing = false;
        }
    }

    private final class Root extends FileElement {
        Root(IElementType type) { super(type, PsiFileImpl.this.text); }

        @Override public boolean isParsed() { return PsiFileImpl.this.isContentsLoaded(); }
        @Override public LighterAST getLighterAST() { return lightTree(this); }
        @Override public IElementType getElementType() { return fileType; }
        @Override public PsiFile getPsi() { return PsiFileImpl.this; }
        @Override public PsiFile getContainingFile() { return PsiFileImpl.this; }
        @Override public Project getProject() { return PsiFileImpl.this.getProject(); }
        @Override public boolean isValid() { return PsiFileImpl.this.isValid(); }
        @Override public String getText() { return PsiFileImpl.this.getText(); }
        @Override public TextRange getTextRange() { return PsiFileImpl.this.getTextRange(); }
        @Override public int getTextLength() { return PsiFileImpl.this.getTextLength(); }
        @Override public int getStartOffset() { return 0; }
        @Override public ASTNode getFirstChildNode() { return parsedFirstChild(); }
    }
}
