package com.intellij.formatting;

import com.intellij.lang.ASTNode;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.util.TextRange;
import com.intellij.psi.PsiDocumentManager;
import com.intellij.psi.PsiFile;
import com.intellij.psi.codeStyle.CodeStyleSettings;
import com.intellij.util.IncorrectOperationException;
import java.util.Objects;

public final class FormattingModelProvider {
    public static FormattingModel createFormattingModelForPsiFile(PsiFile file, Block root, CodeStyleSettings settings) {
        return new Model(file, root);
    }
    private static final class Model implements FormattingModel, FormattingDocumentModel {
        private final Block root;
        private final PsiDocumentManager manager;
        private final Document document;
        Model(PsiFile file, Block root) {
            this.root = Objects.requireNonNull(root);
            manager = PsiDocumentManager.getInstance(file.getProject());
            document = Objects.requireNonNull(manager.getDocument(file), "Missing PSI document");
        }
        @Override public Block getRootBlock() { return root; }
        @Override public FormattingDocumentModel getDocumentModel() { return this; }
        @Override public Document getDocument() { return document; }
        @Override public int getLineNumber(int offset) { return document.getLineNumber(offset); }
        @Override public int getLineStartOffset(int line) { return document.getLineStartOffset(line); }
        @Override public int getTextLength() { return document.getTextLength(); }
        @Override public CharSequence getText(TextRange range) { return document.getText(range); }
        @Override public boolean containsWhiteSpaceSymbolsOnly(int start, int end) {
            return document.getText(new TextRange(start, end)).isBlank();
        }
        @Override public CharSequence adjustWhiteSpaceIfNecessary(CharSequence text, int start, int end, ASTNode node, boolean changed) {
            if (!text.toString().isBlank()) throw new IncorrectOperationException("Expected whitespace");
            return text;
        }
        @Override public TextRange replaceWhiteSpace(TextRange range, String text) {
            if (!text.isBlank() || !containsWhiteSpaceSymbolsOnly(range.getStartOffset(), range.getEndOffset()))
                throw new IncorrectOperationException("Formatting would overwrite non-whitespace");
            if (!document.isWritable()) throw new IncorrectOperationException("Read-only document");
            document.replaceString(range.getStartOffset(), range.getEndOffset(), text);
            return TextRange.from(range.getStartOffset(), text.length());
        }
        @Override public TextRange shiftIndentInsideRange(ASTNode node, TextRange range, int shift) {
            if (Math.abs((long) shift) > 4096) throw new IllegalArgumentException("Invalid indentation");
            int end = range.getEndOffset();
            for (int line = document.getLineNumber(end); line >= 0; line--) {
                int start = document.getLineStartOffset(line);
                if (start < range.getStartOffset()) break;
                if (start >= range.getEndOffset()) continue;
                int stop = start;
                var chars = document.getCharsSequence();
                while (stop < Math.min(document.getLineEndOffset(line), end) && chars.charAt(stop) == ' ') stop++;
                int delta = Math.max(start - stop, shift);
                replaceWhiteSpace(new TextRange(start, stop), " ".repeat(stop - start + delta));
                end += delta;
            }
            return new TextRange(range.getStartOffset(), end);
        }
        @Override public void commitChanges() { manager.commitDocument(document); }
    }
}
