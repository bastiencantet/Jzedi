package com.intellij.codeInsight.lookup;

import com.intellij.codeInsight.completion.PrefixMatcher;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.editor.colors.ColorKey;
import com.intellij.openapi.project.Project;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import java.awt.Rectangle;
import java.util.List;

public interface Lookup {
    char NORMAL_SELECT_CHAR = '\n';
    char REPLACE_SELECT_CHAR = '\t';
    char COMPLETE_STATEMENT_SELECT_CHAR = '\r';
    char AUTO_INSERT_SELECT_CHAR = '\0';
    ColorKey LOOKUP_COLOR = ColorKey.createColorKey("LOOKUP_COLOR");

    int getLookupStart();
    LookupElement getCurrentItem();
    void addLookupListener(LookupListener listener);
    void removeLookupListener(LookupListener listener);
    Rectangle getBounds();
    Rectangle getCurrentItemBounds();
    boolean isPositionedAboveCaret();
    PsiElement getPsiElement();
    Editor getEditor();
    Editor getTopLevelEditor();
    Project getProject();
    PsiFile getPsiFile();
    boolean isCompletion();
    List<LookupElement> getItems();
    boolean isFocused();
    String itemPattern(LookupElement item);
    PrefixMatcher itemMatcher(LookupElement item);
    boolean isSelectionTouched();
    List<String> getAdvertisements();
}
