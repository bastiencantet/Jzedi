package com.intellij.psi.impl;

import com.intellij.lang.ASTNode;
import com.intellij.lang.Language;
import com.intellij.navigation.ItemPresentation;
import com.intellij.openapi.util.TextRange;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiNamedElement;
import com.intellij.util.IncorrectOperationException;
import javax.swing.Icon;

/** A synthetic leaf can represent a navigation target that has no syntax node. */
public abstract class FakePsiElement extends PsiElementBase implements PsiNamedElement, ItemPresentation {
    @Override public ItemPresentation getPresentation() { return this; }
    @Override public String getPresentableText() { return getName(); }
    @Override public Language getLanguage() { return Language.ANY; }
    @Override public PsiElement[] getChildren() { return EMPTY_ARRAY; }
    @Override public PsiElement getFirstChild() { return null; }
    @Override public PsiElement getLastChild() { return null; }
    @Override public PsiElement getNextSibling() { return null; }
    @Override public PsiElement getPrevSibling() { return null; }
    @Override public TextRange getTextRange() { return null; }
    @Override public int getStartOffsetInParent() { return 0; }
    @Override public int getTextLength() { return 0; }
    @Override public int getTextOffset() { return 0; }
    @Override public String getText() { return null; }
    @Override public char[] textToCharArray() { return new char[0]; }
    @Override public boolean textContains(char value) { return false; }
    @Override public boolean textMatches(CharSequence text) { return text != null && text.length() == 0; }
    @Override public ASTNode getNode() { return null; }
    @Override public PsiElement findElementAt(int offset) { return null; }
    @Override public boolean isPhysical() { return false; }
    @Override public final Icon getIcon(int flags) { return getIcon(false); }
    @Override protected final Icon getElementIcon(int flags) { return getIcon(false); }
    @Override public Icon getIcon(boolean unused) { return null; }
    @Override public PsiElement setName(String name) { throw new IncorrectOperationException("Cannot rename this target"); }
}
