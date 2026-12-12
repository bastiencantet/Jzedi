package potpourri;

import com.intellij.lang.Language;
import com.intellij.psi.*;
import java.io.*;
import java.util.*;

class Snapshot extends Element implements PsiFile {
    final String name, source;
    private Language language;
    com.intellij.openapi.editor.Document document;
    com.intellij.openapi.project.Project project;
    boolean valid = true;
    boolean diskBacked;
    com.intellij.openapi.vfs.VirtualFile virtualFile;
    @Override public com.intellij.openapi.vfs.VirtualFile getVirtualFile() { return virtualFile; }

    Snapshot(String name, String source) {
        super(null, "file", 0, source.length());
        this.name = name;
        this.source = source;
        file = this;
    }

    @Override public String getName() { return name; }
    @Override public Language getLanguage() {
        return language == null ? Language.forFileName(name) : language;
    }

    static Snapshot create(String name, String source) {
        return create(name, source, Language.forFileName(name));
    }

    static Snapshot create(String name, String source, Language language) {
        Language base = language;
        while (base != null && base != org.jetbrains.yaml.YAMLLanguage.INSTANCE) base = base.getBaseLanguage();
        Snapshot snapshot = base == null ? new Snapshot(name, source) : new YamlSnapshot(name, source);
        snapshot.language = language;
        return snapshot;
    }

    Element child(Element parent, String kind, int start, int end) {
        return new Element(parent, kind, start, end);
    }

    static Snapshot read(DataInputStream in) throws IOException {
        Snapshot file = create(Bridge.string(in), Bridge.string(in));
        int count = in.readInt();
        List<Element> nodes = new ArrayList<>();
        nodes.add(file);
        for (int i = 0; i < count; i++) {
            Element parent = nodes.get(in.readInt());
            int start = in.readInt(), end = in.readInt();
            if (start < parent.getTextOffset() || end > parent.getTextRange().getEndOffset())
                throw new IOException("Syntax range outside parent");
            nodes.add(file.child(parent, Bridge.string(in), start, end));
        }
        return file;
    }
}
