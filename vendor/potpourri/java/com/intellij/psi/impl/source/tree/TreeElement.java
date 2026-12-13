package com.intellij.psi.impl.source.tree;

import com.intellij.extapi.psi.ASTWrapperPsiElement;
import com.intellij.lang.ASTFactory;
import com.intellij.lang.ASTNode;
import com.intellij.lang.Language;
import com.intellij.lang.LighterASTNode;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.TextRange;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import com.intellij.psi.tree.IElementType;
import com.intellij.util.IncorrectOperationException;
import java.util.Objects;
import potpourri.Element;

/** A factory-created node keeps its identity while a single parse owns the text and links. */
public abstract class TreeElement extends Element implements LighterASTNode {
    public static final TreeElement[] EMPTY_ARRAY = new TreeElement[0];
    private final String detached;
    private ASTNode syntax;
    private ASTWrapperPsiElement navigation;

    public TreeElement(IElementType type) { this(type, ""); }

    protected TreeElement(IElementType type, CharSequence text) {
        super(null, Objects.requireNonNull(type), 0, text.length());
        detached = text.toString();
    }

    protected TreeElement(Element parent, IElementType type, int start, int end) {
        super(Objects.requireNonNull(parent), type, start, end);
        detached = null;
    }

    public final synchronized void attachToParse(ASTFactory.Binding binding) {
        if (syntax != null || detached == null) throw new IllegalStateException("A syntax node cannot be reused");
        syntax = binding.node();
        navigation = new ASTWrapperPsiElement(this);
    }

    protected final boolean isAttachedToParse() { return syntax != null; }

    @Override public IElementType getTokenType() { return getElementType(); }
    @Override public int getEndOffset() { return getTextRange().getEndOffset(); }
    @Override public int getTextOffset() { return syntax == null ? super.getTextOffset() : syntax.getStartOffset(); }
    @Override public TextRange getTextRange() { return syntax == null ? super.getTextRange() : syntax.getTextRange(); }
    @Override public int getTextLength() { return syntax == null ? super.getTextLength() : syntax.getTextLength(); }
    @Override public String getText() {
        if (syntax != null) return syntax.getText();
        return detached != null ? detached : super.getText();
    }

    @Override public ASTNode getTreeParent() { return syntax == null ? super.getTreeParent() : syntax.getTreeParent(); }
    @Override public ASTNode getFirstChildNode() { return syntax == null ? super.getFirstChildNode() : syntax.getFirstChildNode(); }
    @Override public ASTNode getLastChildNode() { return syntax == null ? super.getLastChildNode() : syntax.getLastChildNode(); }
    @Override public ASTNode getTreePrev() { return syntax == null ? super.getTreePrev() : syntax.getTreePrev(); }
    @Override public ASTNode getTreeNext() { return syntax == null ? super.getTreeNext() : syntax.getTreeNext(); }

    @Override public Language getLanguage() { return detached == null ? super.getLanguage() : getElementType().getLanguage(); }
    @Override public Project getProject() {
        if (navigation != null) return navigation.getProject();
        if (detached != null) throw new IllegalStateException("Detached syntax node has no project");
        return super.getProject();
    }
    @Override public PsiFile getContainingFile() { return navigation == null ? super.getContainingFile() : navigation.getContainingFile(); }
    @Override public PsiElement getParent() { return navigation == null ? super.getParent() : navigation.getParent(); }
    @Override public PsiElement getFirstChild() { return navigation == null ? super.getFirstChild() : navigation.getFirstChild(); }
    @Override public PsiElement getLastChild() { return navigation == null ? super.getLastChild() : navigation.getLastChild(); }
    @Override public PsiElement getPrevSibling() { return navigation == null ? super.getPrevSibling() : navigation.getPrevSibling(); }
    @Override public PsiElement getNextSibling() { return navigation == null ? super.getNextSibling() : navigation.getNextSibling(); }
    @Override public PsiElement[] getChildren() { return navigation == null ? super.getChildren() : navigation.getChildren(); }
    @Override public PsiElement findElementAt(int offset) {
        return navigation == null ? super.findElementAt(offset) : navigation.findElementAt(offset);
    }
    @Override public boolean isValid() {
        return navigation == null ? detached == null && super.isValid() : navigation.isValid();
    }
    @Override public boolean isWritable() { return detached == null && super.isWritable(); }
    @Override public void delete() {
        if (detached != null) throw new IncorrectOperationException("Factory-created syntax is read-only");
        super.delete();
    }
}
