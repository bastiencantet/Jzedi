package com.intellij.codeInsight.lookup;

import com.intellij.codeInsight.completion.InsertHandler;
import com.intellij.codeInsight.completion.InsertionContext;
import com.intellij.ide.IconProvider;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFileSystemItem;
import com.intellij.psi.PsiNamedElement;
import java.awt.Color;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;
import javax.swing.Icon;

public final class LookupElementBuilder extends LookupElement {
    private String lookup;
    private final Object object;
    private InsertHandler<LookupElement> handler;
    private LookupElementRenderer<LookupElement> renderer;
    private LookupElementRenderer<LookupElement> expensiveRenderer;
    private LookupElementPresentation presentation;
    private PsiElement psi;
    private Set<String> strings;
    private boolean caseSensitive = true;

    private LookupElementBuilder(Object object, String lookup) {
        this.object = Objects.requireNonNull(object);
        this.lookup = Objects.requireNonNull(lookup);
        strings = Set.of(lookup);
    }

    private LookupElementBuilder(LookupElementBuilder source) {
        lookup = source.lookup;
        object = source.object;
        handler = source.handler;
        renderer = source.renderer;
        expensiveRenderer = source.expensiveRenderer;
        presentation = source.presentation;
        psi = source.psi;
        strings = source.strings;
        caseSensitive = source.caseSensitive;
        source.copyUserDataTo(this);
    }

    public static LookupElementBuilder create(String lookup) { return create(lookup, lookup); }
    public static LookupElementBuilder create(Object value) { return create(value, value.toString()); }
    public static LookupElementBuilder create(Object value, String lookup) { return new LookupElementBuilder(value, lookup); }
    public static LookupElementBuilder create(PsiNamedElement value) { return create(value, value.getName()); }

    public static LookupElementBuilder createWithIcon(PsiNamedElement value) {
        Icon icon = value instanceof PsiFileSystemItem file ? file.getIcon(0) : IconProvider.findIcon(value, 0);
        return create(value).withIcon(icon);
    }

    private LookupElementBuilder changed(Consumer<LookupElementBuilder> change) {
        var copy = new LookupElementBuilder(this);
        change.accept(copy);
        return copy;
    }

    private LookupElementBuilder style(Consumer<LookupElementPresentation> change) {
        return changed(copy -> {
            var styled = new LookupElementPresentation();
            if (presentation == null) styled.setItemText(lookup);
            else styled.copyFrom(presentation);
            change.accept(styled);
            copy.presentation = styled;
        });
    }

    public LookupElementBuilder withInsertHandler(InsertHandler<LookupElement> handler) {
        return changed(copy -> copy.handler = handler);
    }

    public LookupElementBuilder withRenderer(LookupElementRenderer<LookupElement> renderer) {
        return changed(copy -> copy.renderer = renderer);
    }

    public LookupElementBuilder withExpensiveRenderer(LookupElementRenderer<LookupElement> renderer) {
        return changed(copy -> copy.expensiveRenderer = renderer);
    }

    public LookupElementBuilder withLookupString(String alias) { return withLookupStrings(Set.of(alias)); }

    public LookupElementBuilder withLookupStrings(Collection<String> aliases) {
        return changed(copy -> {
            var result = new LinkedHashSet<>(strings);
            for (String alias : aliases) result.add(Objects.requireNonNull(alias));
            copy.strings = Collections.unmodifiableSet(result);
        });
    }

    public LookupElementBuilder withBaseLookupString(String lookup) {
        Objects.requireNonNull(lookup);
        return withLookupString(lookup).changed(copy -> copy.lookup = lookup);
    }

    public LookupElementBuilder withCaseSensitivity(boolean value) { return changed(copy -> copy.caseSensitive = value); }
    public LookupElementBuilder withPsiElement(PsiElement value) { return changed(copy -> copy.psi = value); }
    public LookupElementBuilder withIcon(Icon icon) { return style(view -> view.setIcon(icon)); }
    public LookupElementBuilder withPresentableText(String text) { return style(view -> view.setItemText(text)); }
    public LookupElementBuilder withItemTextForeground(Color color) { return style(view -> view.setItemTextForeground(color)); }
    public LookupElementBuilder withItemTextUnderlined(boolean value) { return style(view -> view.setItemTextUnderlined(value)); }
    public LookupElementBuilder withItemTextItalic(boolean value) { return style(view -> view.setItemTextItalic(value)); }
    public LookupElementBuilder bold() { return withBoldness(true); }
    public LookupElementBuilder withBoldness(boolean value) { return style(view -> view.setItemTextBold(value)); }
    public LookupElementBuilder strikeout() { return withStrikeoutness(true); }
    public LookupElementBuilder withStrikeoutness(boolean value) { return style(view -> view.setStrikeout(value)); }
    public LookupElementBuilder withTailText(String text) { return withTailText(text, false); }
    public LookupElementBuilder withTailText(String text, boolean grayed) { return style(view -> view.setTailText(text, grayed)); }
    public LookupElementBuilder appendTailText(String text, boolean grayed) { return style(view -> view.appendTailText(text, grayed)); }
    public LookupElementBuilder withTypeText(String text) { return withTypeText(text, false); }
    public LookupElementBuilder withTypeText(String text, boolean grayed) { return withTypeText(text, null, grayed); }
    public LookupElementBuilder withTypeText(String text, Icon icon, boolean grayed) {
        return style(view -> {
            view.setTypeText(text, icon);
            view.setTypeGrayed(grayed);
        });
    }

    public LookupElementBuilder withTypeIconRightAligned(boolean value) { return style(view -> view.setTypeIconRightAligned(value)); }
    public LookupElement withAutoCompletionPolicy(AutoCompletionPolicy policy) { return policy.applyPolicy(this); }

    @Override public String getLookupString() { return lookup; }
    @Override public Set<String> getAllLookupStrings() { return strings; }
    @Override public Object getObject() { return object; }
    @Override public PsiElement getPsiElement() { return psi == null ? super.getPsiElement() : psi; }
    @Override public boolean isCaseSensitive() { return caseSensitive; }
    public InsertHandler<LookupElement> getInsertHandler() { return handler; }
    public LookupElementRenderer<LookupElement> getRenderer() { return renderer; }
    @Override public LookupElementRenderer<? extends LookupElement> getExpensiveRenderer() { return expensiveRenderer; }

    @Override public void renderElement(LookupElementPresentation view) {
        if (renderer != null) renderer.renderElement(this, view);
        else if (presentation != null) view.copyFrom(presentation);
        else super.renderElement(view);
    }

    @Override public void handleInsert(InsertionContext context) {
        if (handler != null) handler.handleInsert(context, this);
    }

    private static Class<?> implementationClass(Object value) {
        return value == null ? null : value.getClass();
    }

    @Override public boolean equals(Object other) {
        return other instanceof LookupElementBuilder that && lookup.equals(that.lookup) && object.equals(that.object)
                && implementationClass(handler) == implementationClass(that.handler)
                && implementationClass(renderer) == implementationClass(that.renderer);
    }

    @Override public int hashCode() {
        return Objects.hash(lookup, object, implementationClass(handler), implementationClass(renderer));
    }
}
