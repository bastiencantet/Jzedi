package com.intellij.lang.annotation;

import com.intellij.lang.ASTNode;
import com.intellij.openapi.util.TextRange;
import com.intellij.psi.PsiElement;

public interface AnnotationHolder {
    default AnnotationBuilder newAnnotation(HighlightSeverity severity, String message) {
        throw new IllegalStateException("Use the standard annotation holder");
    }
    default AnnotationBuilder newSilentAnnotation(HighlightSeverity severity) {
        throw new IllegalStateException("Use the standard annotation holder");
    }

    default Annotation createErrorAnnotation(PsiElement element, String message) {
        return annotation(HighlightSeverity.ERROR, message).range(element).createAnnotation();
    }
    default Annotation createErrorAnnotation(ASTNode node, String message) {
        return annotation(HighlightSeverity.ERROR, message).range(node).createAnnotation();
    }
    default Annotation createErrorAnnotation(TextRange range, String message) {
        return createAnnotation(HighlightSeverity.ERROR, range, message);
    }
    default Annotation createWarningAnnotation(PsiElement element, String message) {
        return annotation(HighlightSeverity.WARNING, message).range(element).createAnnotation();
    }
    default Annotation createWarningAnnotation(ASTNode node, String message) {
        return annotation(HighlightSeverity.WARNING, message).range(node).createAnnotation();
    }
    default Annotation createWarningAnnotation(TextRange range, String message) {
        return createAnnotation(HighlightSeverity.WARNING, range, message);
    }
    default Annotation createWeakWarningAnnotation(PsiElement element, String message) {
        return annotation(HighlightSeverity.WEAK_WARNING, message).range(element).createAnnotation();
    }
    default Annotation createWeakWarningAnnotation(TextRange range, String message) {
        return createAnnotation(HighlightSeverity.WEAK_WARNING, range, message);
    }
    default Annotation createInfoAnnotation(PsiElement element, String message) {
        return annotation(HighlightSeverity.INFORMATION, message).range(element).createAnnotation();
    }
    default Annotation createInfoAnnotation(ASTNode node, String message) {
        return annotation(HighlightSeverity.INFORMATION, message).range(node).createAnnotation();
    }
    default Annotation createInfoAnnotation(TextRange range, String message) {
        return createAnnotation(HighlightSeverity.INFORMATION, range, message);
    }
    default Annotation createAnnotation(HighlightSeverity severity, TextRange range, String message) {
        return annotation(severity, message).range(range).createAnnotation();
    }
    default Annotation createAnnotation(HighlightSeverity severity, TextRange range, String message, String tooltip) {
        return annotation(severity, message).range(range).tooltip(tooltip).createAnnotation();
    }
    private AnnotationBuilder annotation(HighlightSeverity severity, String message) {
        return message == null ? newSilentAnnotation(severity) : newAnnotation(severity, message);
    }

    AnnotationSession getCurrentAnnotationSession();
    boolean isBatchMode();
}
