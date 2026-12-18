package com.intellij.codeInsight.completion;

import com.intellij.lang.Language;
import com.intellij.openapi.editor.Caret;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.project.Project;
import com.intellij.psi.PsiFile;
import java.util.Objects;

public class CompletionInitializationContext {
    public static final OffsetKey START_OFFSET = OffsetKey.create("startOffset", false);
    public static final OffsetKey SELECTION_END_OFFSET = OffsetKey.create("selectionEnd");
    public static final OffsetKey IDENTIFIER_END_OFFSET = OffsetKey.create("identifierEnd");
    public static final String DUMMY_IDENTIFIER_TRIMMED = "IntellijIdeaRulezzz";
    public static final String DUMMY_IDENTIFIER = DUMMY_IDENTIFIER_TRIMMED + " ";

    private final Editor editor;
    private final Caret caret;
    private final Language language;
    private final PsiFile file;
    private final CompletionType type;
    private final int invocationCount;
    private final OffsetMap offsets;
    private String dummyIdentifier = DUMMY_IDENTIFIER;

    public CompletionInitializationContext(Editor editor, Caret caret, Language language, PsiFile file,
                                             CompletionType type, int invocationCount) {
        this.editor = Objects.requireNonNull(editor);
        this.caret = Objects.requireNonNull(caret);
        this.language = Objects.requireNonNull(language);
        this.file = Objects.requireNonNull(file);
        this.type = Objects.requireNonNull(type);
        this.invocationCount = invocationCount;
        int start = calcStartOffset(caret);
        int selectionEnd = calcSelectionEnd(caret);
        int identifierEnd = calcDefaultIdentifierEnd(editor, selectionEnd);
        offsets = new OffsetMap(editor.getDocument());
        try {
            offsets.addOffset(START_OFFSET, start);
            offsets.addOffset(SELECTION_END_OFFSET, selectionEnd);
            offsets.addOffset(IDENTIFIER_END_OFFSET, identifierEnd);
        } catch (RuntimeException | Error failure) {
            offsets.dispose();
            throw failure;
        }
    }

    public static int calcSelectionEnd(Caret caret) { return caret.getSelectionEnd(); }
    public static int calcStartOffset(Caret caret) { return caret.getSelectionStart(); }

    public static int calcDefaultIdentifierEnd(Editor editor, int offset) {
        CharSequence document = editor.getDocument().getCharsSequence();
        while (offset < document.length()) {
            int point = Character.codePointAt(document, offset);
            if (!Character.isJavaIdentifierPart(point)) break;
            offset += Character.charCount(point);
        }
        return offset;
    }

    public void setDummyIdentifier(String text) { dummyIdentifier = Objects.requireNonNull(text); }
    public String getDummyIdentifier() { return dummyIdentifier; }
    public Language getPositionLanguage() { return language; }
    public Editor getEditor() { return editor; }
    public Caret getCaret() { return caret; }
    public CompletionType getCompletionType() { return type; }
    public Project getProject() { return file.getProject(); }
    public PsiFile getFile() { return file; }
    public OffsetMap getOffsetMap() { return offsets; }
    public int getStartOffset() { return offsets.getOffset(START_OFFSET); }
    public int getSelectionEndOffset() { return offsets.getOffset(SELECTION_END_OFFSET); }
    public int getIdentifierEndOffset() { return offsets.getOffset(IDENTIFIER_END_OFFSET); }
    public int getReplacementOffset() { return getIdentifierEndOffset(); }
    public int getInvocationCount() { return invocationCount; }
    public void setReplacementOffset(int offset) { offsets.addOffset(IDENTIFIER_END_OFFSET, offset); }
}
