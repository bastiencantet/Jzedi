package com.intellij.codeInsight.lookup;

import com.intellij.codeInsight.completion.InsertHandler;
import com.intellij.codeInsight.completion.InsertionContext;
import com.intellij.openapi.util.ClassConditionKey;
import com.intellij.psi.PsiElement;
import java.util.Objects;
import java.util.Set;

public abstract class LookupElementDecorator<T extends LookupElement> extends LookupElement {
    private final T delegate;

    protected LookupElementDecorator(T delegate) {
        this.delegate = Objects.requireNonNull(delegate);
        delegate.copyCopyableDataTo(this);
    }

    public T getDelegate() { return delegate; }
    @Override public boolean isValid() { return delegate.isValid(); }
    @Override public String getLookupString() { return delegate.getLookupString(); }
    @Override public Set<String> getAllLookupStrings() { return delegate.getAllLookupStrings(); }
    @Override public Object getObject() { return delegate.getObject(); }
    @Override public PsiElement getPsiElement() { return delegate.getPsiElement(); }
    @Override public AutoCompletionPolicy getAutoCompletionPolicy() { return delegate.getAutoCompletionPolicy(); }
    @Override public boolean requiresCommittedDocuments() { return delegate.requiresCommittedDocuments(); }
    @Override public boolean isCaseSensitive() { return delegate.isCaseSensitive(); }
    @Override public boolean isWorthShowingInAutoPopup() { return delegate.isWorthShowingInAutoPopup(); }
    @Override public String toString() { return delegate.toString(); }
    @Override public void renderElement(LookupElementPresentation presentation) { delegate.renderElement(presentation); }
    @Override public LookupElementRenderer<? extends LookupElement> getExpensiveRenderer() { return delegate.getExpensiveRenderer(); }

    @Override public void handleInsert(InsertionContext context) {
        var decoratorHandler = getDecoratorInsertHandler();
        if (decoratorHandler != null) {
            decoratorHandler.handleInsert(context, this);
            return;
        }
        var delegateHandler = getDelegateInsertHandler();
        if (delegateHandler != null) delegateHandler.handleInsert(context, delegate);
        else delegate.handleInsert(context);
    }

    public InsertHandler<T> getDelegateInsertHandler() { return null; }
    public InsertHandler<? super LookupElementDecorator<T>> getDecoratorInsertHandler() { return null; }

    @Override public <V> V as(ClassConditionKey<V> type) {
        var own = super.as(type);
        return own == null ? delegate.as(type) : own;
    }
    @Override public <V> V as(Class<V> type) {
        var own = super.as(type);
        return own == null ? delegate.as(type) : own;
    }
    @Override public boolean equals(Object other) {
        return other != null && other.getClass() == getClass() && delegate.equals(((LookupElementDecorator<?>) other).delegate);
    }
    @Override public int hashCode() { return delegate.hashCode(); }

    public static <T extends LookupElement> LookupElementDecorator<T> withInsertHandler(T delegate,
            InsertHandler<? super LookupElementDecorator<T>> handler) {
        Objects.requireNonNull(handler);
        return new LookupElementDecorator<>(delegate) {
            @Override public InsertHandler<? super LookupElementDecorator<T>> getDecoratorInsertHandler() { return handler; }
        };
    }

    public static <T extends LookupElement> LookupElementDecorator<T> withDelegateInsertHandler(T delegate, InsertHandler<T> handler) {
        Objects.requireNonNull(handler);
        return new LookupElementDecorator<>(delegate) {
            @Override public InsertHandler<T> getDelegateInsertHandler() { return handler; }
        };
    }

    public static <T extends LookupElement> LookupElementDecorator<T> withRenderer(T delegate,
            LookupElementRenderer<? super LookupElementDecorator<T>> renderer) {
        Objects.requireNonNull(renderer);
        return new LookupElementDecorator<>(delegate) {
            @Override public void renderElement(LookupElementPresentation presentation) { renderer.renderElement(this, presentation); }
        };
    }

    public static boolean isDecoratedWithInsertHandler(LookupElement value) {
        for (var element = value; element instanceof LookupElementDecorator<?> decorator; element = decorator.getDelegate()) {
            if (decorator.getDelegateInsertHandler() != null || decorator.getDecoratorInsertHandler() != null) return true;
        }
        return false;
    }
}
