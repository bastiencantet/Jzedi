package potpourri;

import com.intellij.psi.PsiElement;
import java.util.ArrayList;
import java.util.List;
import org.jetbrains.yaml.psi.YAMLDocument;
import org.jetbrains.yaml.psi.YAMLFile;
import org.jetbrains.yaml.psi.YAMLValue;

/** Typed views over the YAML syntax nodes supplied by the editor. */
final class YamlSnapshot extends Snapshot implements YAMLFile {
    YamlSnapshot(String name, String source) { super(name, source); }

    @Override Element child(Element parent, String kind, int start, int end) {
        if (parent == this && kind.equals("document")) return new Doc(parent, kind, start, end);
        if (kind.equals("block_node") || kind.equals("flow_node"))
            return new Value(parent, kind, start, end);
        return super.child(parent, kind, start, end);
    }

    @Override public List<YAMLDocument> getDocuments() {
        if (!isValid()) throw new IllegalStateException("The YAML snapshot is stale");
        List<YAMLDocument> documents = new ArrayList<>();
        for (PsiElement child : getChildren()) {
            if (child instanceof YAMLDocument document) documents.add(document);
            else if (!child.getNode().getElementType().toString().equals("comment"))
                throw new UnsupportedOperationException("Unrecognized YAML file syntax");
        }
        if (documents.isEmpty() && getFirstChild() == null && !source.isBlank())
            throw new UnsupportedOperationException("YAML documents require an editor syntax tree");
        return List.copyOf(documents);
    }

    private static final class Doc extends Element implements YAMLDocument {
        Doc(Element parent, String kind, int start, int end) { super(parent, kind, start, end); }

        @Override public YAMLValue getTopLevelValue() {
            if (!isValid()) throw new IllegalStateException("The YAML document is stale");
            for (PsiElement child : getChildren()) {
                if (child instanceof YAMLValue value) return value;
                switch (child.getNode().getElementType().toString()) {
                    case "---", "...", "comment", "yaml_directive", "tag_directive", "reserved_directive" -> {}
                    default -> throw new UnsupportedOperationException("Unrecognized YAML document syntax");
                }
            }
            return null;
        }
    }

    private static final class Value extends Element implements YAMLValue {
        Value(Element parent, String kind, int start, int end) { super(parent, kind, start, end); }

        @Override public PsiElement getTag() {
            if (!isValid()) throw new IllegalStateException("The YAML value is stale");
            for (PsiElement child : getChildren()) {
                if (child.getNode().getElementType().toString().equals("tag")) return child;
            }
            return null;
        }
    }
}
