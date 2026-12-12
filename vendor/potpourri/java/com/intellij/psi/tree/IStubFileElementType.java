package com.intellij.psi.tree;

import com.intellij.lang.Language;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.StubBuilder;
import com.intellij.psi.stubs.DefaultStubBuilder;
import com.intellij.psi.stubs.IndexSink;
import com.intellij.psi.stubs.PsiFileStub;
import com.intellij.psi.stubs.PsiFileStubImpl;
import com.intellij.psi.stubs.StubElement;
import com.intellij.psi.stubs.StubInputStream;
import com.intellij.psi.stubs.StubOutputStream;

import java.io.IOException;
import java.util.Objects;

public class IStubFileElementType<T extends PsiFileStub<?>> extends StubFileElementType<T> {
    public IStubFileElementType(Language language) { super(language); }
    public IStubFileElementType(String name, Language language) { super(name, language); }

    public int getStubVersion() {
        if (getLanguage() instanceof com.intellij.psi.templateLanguages.TemplateLanguage) {
            throw new UnsupportedOperationException("Template stub versions require a parser registry");
        }
        return 0;
    }
    public StubBuilder getBuilder() { return new DefaultStubBuilder(); }
    @Override public String getExternalId() { return DEFAULT_EXTERNAL_ID; }

    // The base file stub has no payload or index contributions of its own.
    @Override public void serialize(T stub, StubOutputStream output) throws IOException {
        Objects.requireNonNull(stub);
        Objects.requireNonNull(output);
    }

    @SuppressWarnings("unchecked")
    @Override public T deserialize(StubInputStream input, StubElement<?> parent) throws IOException {
        Objects.requireNonNull(input);
        if (parent != null) throw new IOException("A file stub cannot be deserialized as a child");
        return (T) new PsiFileStubImpl<>(null, this);
    }

    @Override public void indexStub(T stub, IndexSink sink) {
        Objects.requireNonNull(stub);
        Objects.requireNonNull(sink);
    }

    public boolean shouldBuildStubFor(VirtualFile file) { return file.isValid() && !file.isDirectory(); }
}
