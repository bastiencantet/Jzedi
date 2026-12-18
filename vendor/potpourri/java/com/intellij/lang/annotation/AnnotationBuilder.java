package com.intellij.lang.annotation;

import com.intellij.codeInsight.daemon.HighlightDisplayKey;
import com.intellij.codeInsight.daemon.QuickFixActionRegistrar;
import com.intellij.codeInsight.intention.CommonIntentionAction;
import com.intellij.codeInsight.intention.IntentionAction;
import com.intellij.codeInspection.LocalQuickFix;
import com.intellij.codeInspection.ProblemDescriptor;
import com.intellij.codeInspection.ProblemHighlightType;
import com.intellij.lang.ASTNode;
import com.intellij.openapi.editor.colors.TextAttributesKey;
import com.intellij.openapi.editor.markup.GutterIconRenderer;
import com.intellij.openapi.editor.markup.TextAttributes;
import com.intellij.openapi.util.TextRange;
import com.intellij.psi.PsiElement;
import java.util.function.Consumer;

public interface AnnotationBuilder {
    AnnotationBuilder range(TextRange range);
    AnnotationBuilder range(ASTNode node);
    AnnotationBuilder range(PsiElement element);
    AnnotationBuilder afterEndOfLine();
    AnnotationBuilder fileLevel();
    AnnotationBuilder gutterIconRenderer(GutterIconRenderer renderer);
    AnnotationBuilder problemGroup(ProblemGroup group);
    AnnotationBuilder enforcedTextAttributes(TextAttributes attributes);
    AnnotationBuilder textAttributes(TextAttributesKey key);
    AnnotationBuilder highlightType(ProblemHighlightType type);
    AnnotationBuilder tooltip(String tooltip);
    AnnotationBuilder needsUpdateOnTyping();
    AnnotationBuilder needsUpdateOnTyping(boolean update);
    AnnotationBuilder withFix(IntentionAction fix);
    AnnotationBuilder withFix(CommonIntentionAction fix);
    FixBuilder newFix(IntentionAction fix);
    FixBuilder newFix(CommonIntentionAction fix);
    FixBuilder newLocalQuickFix(LocalQuickFix fix, ProblemDescriptor descriptor);
    AnnotationBuilder withLazyQuickFix(Consumer<? super QuickFixActionRegistrar> calculator);
    void create();
    Annotation createAnnotation();

    interface FixBuilder {
        FixBuilder range(TextRange range);
        FixBuilder key(HighlightDisplayKey key);
        FixBuilder batch();
        FixBuilder universal();
        AnnotationBuilder registerFix();
    }
}
