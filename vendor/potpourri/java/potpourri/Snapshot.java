package potpourri;

import com.intellij.psi.*;
import java.io.*;
import java.util.*;

class Snapshot extends Element implements PsiFile {
    final String name, source;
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

    static Snapshot create(String name, String source) {
        return com.intellij.lang.Language.forFileName(name) == org.jetbrains.yaml.YAMLLanguage.INSTANCE
                ? new YamlSnapshot(name, source) : new Snapshot(name, source);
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
