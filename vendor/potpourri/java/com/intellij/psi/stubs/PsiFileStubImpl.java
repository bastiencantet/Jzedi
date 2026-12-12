package com.intellij.psi.stubs;

import com.intellij.psi.PsiFile;
import com.intellij.psi.tree.IElementType;
import com.intellij.psi.tree.IStubFileElementType;

import java.util.Objects;

public class PsiFileStubImpl<T extends PsiFile> extends StubBase<T> implements PsiFileStub<T> {
    public static final IStubFileElementType<PsiFileStub<?>> TYPE = new IStubFileElementType<>(null);
    private final IStubFileElementType<?> declaredType;
    private T file;
    private String invalidationReason;

    public PsiFileStubImpl(T file) {
        this(file, file != null && file.getNode() != null
                && file.getNode().getElementType() instanceof IStubFileElementType<?> type ? type : TYPE);
    }

    public PsiFileStubImpl(T file, IStubFileElementType<?> type) {
        super(null, (IElementType) null);
        this.file = file;
        this.declaredType = Objects.requireNonNull(type);
    }

    @Override public synchronized T getPsi() { return file; }

    @Override public synchronized void setPsi(T file) {
        this.file = file;
        invalidationReason = null;
    }

    public synchronized void clearPsi(String reason) {
        file = null;
        invalidationReason = reason;
    }

    @Override public synchronized String getInvalidationReason() { return invalidationReason; }
    @Override public IStubFileElementType<?> getType() { return declaredType; }
    @Override public IElementType getElementType() { return getType(); }
    @Override public ObjectStubSerializer<?, ? extends Stub> getStubSerializer() { return getType(); }
}
