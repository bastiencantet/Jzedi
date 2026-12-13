package com.intellij.psi.stubs;

import com.intellij.psi.PsiNamedElement;
import com.intellij.psi.tree.IElementType;
import com.intellij.util.io.StringRef;

public abstract class NamedStubBase<T extends PsiNamedElement> extends StubBase<T> implements NamedStub<T> {
    private final StringRef name;

    protected NamedStubBase(StubElement<?> parent, IStubElementType<?, ?> elementType, StringRef name) {
        this(parent, (IElementType) elementType, name);
    }

    protected NamedStubBase(StubElement<?> parent, IElementType elementType, StringRef name) {
        super(parent, requireElementType(elementType));
        this.name = name;
    }

    protected NamedStubBase(StubElement<?> parent, IStubElementType<?, ?> elementType, String name) {
        this(parent, elementType, StringRef.fromString(name));
    }

    private static IElementType requireElementType(IElementType elementType) {
        if (elementType == null) throw new IllegalArgumentException("Expected a named stub element type");
        return elementType;
    }

    @Override public String getName() { return StringRef.toString(name); }
}
