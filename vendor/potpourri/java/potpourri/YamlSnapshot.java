package potpourri;

import com.intellij.psi.PsiComment;
import com.intellij.psi.PsiElement;
import com.intellij.psi.impl.source.tree.LeafPsiElement;
import com.intellij.psi.tree.IElementType;
import org.jetbrains.yaml.YAMLTokenTypes;
import com.intellij.psi.PsiErrorElement;
import java.util.ArrayList;
import java.util.List;
import java.util.Collection;
import org.jetbrains.yaml.psi.*;

/** Typed views over the YAML syntax nodes supplied by the editor. */
final class YamlSnapshot extends Snapshot implements YAMLFile {
    YamlSnapshot(String name, String source) { super(name, source); }

    private boolean diskParsed;

    void loadDiskDocuments(List<DiskYamlTree.Node> documents) {
        for (var root : documents) {
            var document = new Doc(this, "document", root.start(), root.end());
            projectNode(document, root);
        }
        diskParsed = true;
    }

    private static void projectNode(Element parent, DiskYamlTree.Node node) {
        int start = node.start(), end = node.end();
        switch (node.kind()) {
            case MAPPING -> {
                var mapping = new Mapping(parent, "block_mapping", start, end);
                for (var child : node.children()) projectNode(mapping, child);
            }
            case SEQUENCE -> {
                var sequence = new Sequence(parent, "block_sequence", start, end);
                for (var child : node.children()) {
                    var item = new Item(sequence, "block_sequence_item", child.start(), child.end());
                    projectNode(item, child);
                }
            }
            case PAIR -> {
                var pair = new Pair(parent, "block_mapping_pair", start, end, false, true);
                for (var child : node.children()) projectNode(pair, child);
            }
            case SCALAR -> new DiskScalar(parent, start, end, node.text());
            case QUOTED -> new DiskQuotedScalar(parent, start, end, node.text());
        }
    }

    private static class DiskScalar extends Value implements YAMLScalar {
        private final String decoded;

        DiskScalar(Element parent, int start, int end, String decoded) {
            super(parent, "disk_scalar", start, end);
            this.decoded = decoded;
        }

        @Override public String getTextValue() { requireCurrent(this); return decoded; }
    }

    private static final class DiskQuotedScalar extends DiskScalar implements YAMLQuotedText {
        DiskQuotedScalar(Element parent, int start, int end, String decoded) {
            super(parent, start, end, decoded);
        }
    }

    @Override Element child(Element parent, String kind, int start, int end) {
        if (kind.equals("comment")) return new Comment(parent, start, end);
        if (parent == this && kind.equals("document")) return new Doc(parent, kind, start, end);
        if (kind.equals("ERROR") || kind.startsWith("MISSING: ")) return new SyntaxError(parent, kind, start, end);
        String container = kindOf(parent);
        return switch (kind) {
            case "plain_scalar" -> new Scalar(parent, kind, start, end);
            case "single_quote_scalar", "double_quote_scalar" -> new QuotedScalar(parent, kind, start, end);
            case "block_mapping", "flow_mapping" -> new Mapping(parent, kind, start, end);
            case "block_sequence", "flow_sequence" -> new Sequence(parent, kind, start, end);
            case "block_mapping_pair", "flow_pair" -> {
                if (container.equals("flow_sequence")) {
                    var item = new Item(parent, "flow_sequence_item", start, end);
                    parent = new Mapping(item, "flow_mapping", start, end);
                }
                yield new Pair(parent, kind, start, end, false);
            }
            case "block_sequence_item" -> new Item(parent, kind, start, end);
            case "block_node", "flow_node" -> {
                if (container.equals("flow_sequence")) parent = new Item(parent, "flow_sequence_item", start, end);
                else if (container.equals("flow_mapping")) parent = new Pair(parent, "flow_pair", start, end, true);
                yield new Value(parent, kind, start, end);
            }
            default -> super.child(parent, kind, start, end);
        };
    }

    private static final class Comment extends LeafPsiElement implements PsiComment {
        Comment(Element parent, int start, int end) { super(parent, YAMLTokenTypes.COMMENT, start, end); }
        @Override public IElementType getTokenType() { return getElementType(); }
    }

    private static String kindOf(PsiElement element) { return element.getNode().getElementType().toString(); }

    private static void requireCurrent(PsiElement element) {
        if (!element.isValid()) throw new IllegalStateException("The YAML snapshot is stale");
    }

    private static YAMLValue actualValue(YAMLValue value) {
        if (value instanceof Value && !(value instanceof YAMLCompoundValue)) {
            for (var child : value.getChildren()) if (child instanceof YAMLCompoundValue || child instanceof YAMLScalar) return (YAMLValue) child;
        }
        return value;
    }

    private static <T> List<T> typedChildren(PsiElement element, Class<T> type) {
        requireCurrent(element);
        var result = new ArrayList<T>();
        for (var child : element.getChildren()) if (type.isInstance(child)) result.add(type.cast(child));
        return List.copyOf(result);
    }

    @Override public List<YAMLDocument> getDocuments() {
        if (!isValid()) throw new IllegalStateException("The YAML snapshot is stale");
        List<YAMLDocument> documents = new ArrayList<>();
        for (PsiElement child : getChildren()) {
            if (child instanceof YAMLDocument document) documents.add(document);
            else if (!(child instanceof PsiErrorElement) && !kindOf(child).equals("comment"))
                throw new UnsupportedOperationException("Unrecognized YAML file syntax");
        }
        if (!diskParsed && documents.isEmpty() && getFirstChild() == null && !source.isBlank())
            throw new UnsupportedOperationException("YAML documents require an editor syntax tree");
        return List.copyOf(documents);
    }

    private static final class Doc extends Element implements YAMLDocument {
        Doc(Element parent, String kind, int start, int end) { super(parent, kind, start, end); }

        @Override public YAMLValue getTopLevelValue() {
            if (!isValid()) throw new IllegalStateException("The YAML document is stale");
            for (PsiElement child : getChildren()) {
                if (child instanceof YAMLValue value) return actualValue(value);
                if (child instanceof PsiErrorElement) continue;
                switch (kindOf(child)) {
                    case "---", "...", "comment", "yaml_directive", "tag_directive", "reserved_directive" -> {}
                    default -> throw new UnsupportedOperationException("Unrecognized YAML document syntax");
                }
            }
            return null;
        }
    }

    private static class Value extends Element implements YAMLValue {
        Value(Element parent, String kind, int start, int end) { super(parent, kind, start, end); }

        @Override public PsiElement getTag() {
            if (!isValid()) throw new IllegalStateException("The YAML value is stale");
            for (PsiElement child : getChildren()) {
                if (kindOf(child).equals("tag")) return child;
            }
            if (this instanceof YAMLCompoundValue && getParent() instanceof Value wrapper
                    && !(wrapper instanceof YAMLCompoundValue)) return wrapper.getTag();
            return null;
        }
    }

    private static class Scalar extends Value implements YAMLScalar {
        Scalar(Element parent, String kind, int start, int end) { super(parent, kind, start, end); }

        @Override public String getTextValue() {
            requireCurrent(this);
            String text = getText();
            if (text.indexOf('\n') >= 0 || text.indexOf('\r') >= 0)
                throw new UnsupportedOperationException("Multiline YAML scalar decoding is unavailable");
            return text;
        }
    }

    private static final class QuotedScalar extends Scalar implements YAMLQuotedText {
        QuotedScalar(Element parent, String kind, int start, int end) { super(parent, kind, start, end); }

        @Override public String getTextValue() {
            String text = super.getTextValue();
            if (text.length() < 2) throw new IllegalStateException("Incomplete quoted YAML scalar");
            String content = text.substring(1, text.length() - 1);
            if (text.charAt(0) == '\'') return content.replace("''", "'");
            if (content.indexOf('\\') >= 0)
                throw new UnsupportedOperationException("YAML escape decoding is unavailable");
            return content;
        }
    }

    private static final class Mapping extends Value implements YAMLMapping {
        Mapping(Element parent, String kind, int start, int end) { super(parent, kind, start, end); }

        @Override public String getTextValue() { requireCurrent(this); return getText(); }
        @Override public Collection<YAMLKeyValue> getKeyValues() { return typedChildren(this, YAMLKeyValue.class); }

        @Override public YAMLKeyValue getKeyValueByKey(String key) {
            for (var entry : getKeyValues()) if (entry.getKeyText().equals(key)) return entry;
            return null;
        }

        @Override public void putKeyValue(YAMLKeyValue keyValue) {
            throw new UnsupportedOperationException("Inserting mapping entries requires YAML formatting");
        }

        @Override public void deleteKeyValue(YAMLKeyValue keyValue) {
            requireCurrent(this);
            if (keyValue.getParent() != this) throw new IllegalArgumentException("Unrelated YAML entry");
            if (kindOf(this).equals("flow_mapping"))
                throw new UnsupportedOperationException("Deleting flow entries requires YAML formatting");
            keyValue.delete();
        }
    }

    private static final class Pair extends Element implements YAMLKeyValue {
        private final boolean implicit, projected;

        Pair(Element parent, String kind, int start, int end, boolean implicit) {
            this(parent, kind, start, end, implicit, false);
        }

        Pair(Element parent, String kind, int start, int end, boolean implicit, boolean projected) {
            super(parent, kind, start, end);
            this.implicit = implicit;
            this.projected = projected;
        }

        private YAMLValue element(boolean value) {
            requireCurrent(this);
            var children = getChildren();
            if (projected) return (YAMLValue) children[value ? 1 : 0];
            boolean afterColon = false;
            for (var child : children) {
                if (child instanceof YAMLValue candidate && afterColon == value) return candidate;
                if (kindOf(child).equals(":")) afterColon = true;
            }
            return null;
        }

        @Override public PsiElement getKey() { return element(false); }
        @Override public YAMLValue getValue() {
            if (implicit) { requireCurrent(this); return null; }
            var value = element(true);
            return value == null ? null : actualValue(value);
        }

        @Override public String getKeyText() {
            var key = getKey();
            if (key == null) return "";
            if (projected && key instanceof YAMLScalar scalar) return scalar.getTextValue();
            String text = key.getText();
            if (text.startsWith("'") && text.endsWith("'") && text.length() >= 2)
                return text.substring(1, text.length() - 1).replace("''", "'");
            if (text.startsWith("\"") && text.endsWith("\"") && text.length() >= 2
                    && text.indexOf('\\') < 0 && text.indexOf('\n') < 0)
                return text.substring(1, text.length() - 1);
            return text;
        }

        @Override public String getValueText() {
            var value = getValue();
            return value == null ? "" : value.getText();
        }

        @Override public YAMLMapping getParentMapping() { return (YAMLMapping) getParent(); }

        @Override public void setValue(YAMLValue value) {
            requireCurrent(this);
            var old = element(true);
            if (old == null) throw new UnsupportedOperationException("Adding an empty value requires YAML formatting");
            if (!isWritable() || !value.isValid()) throw new IllegalStateException("The YAML edit is unavailable");
            var range = old.getTextRange();
            if (old.getText().contains("\n") || value.getText().contains("\n"))
                throw new UnsupportedOperationException("Replacing multiline YAML requires indentation handling");
            file.document.replaceString(range.getStartOffset(), range.getEndOffset(), value.getText());
        }
    }

    private static final class Sequence extends Value implements YAMLSequence {
        Sequence(Element parent, String kind, int start, int end) { super(parent, kind, start, end); }

        @Override public String getTextValue() { requireCurrent(this); return getText(); }
        @Override public List<YAMLSequenceItem> getItems() { return typedChildren(this, YAMLSequenceItem.class); }
    }

    private static final class Item extends Element implements YAMLSequenceItem {
        Item(Element parent, String kind, int start, int end) { super(parent, kind, start, end); }

        @Override public YAMLValue getValue() {
            requireCurrent(this);
            for (var child : getChildren()) if (child instanceof YAMLValue value) return actualValue(value);
            return null;
        }

        @Override public Collection<YAMLKeyValue> getKeysValues() {
            return getValue() instanceof YAMLMapping mapping ? mapping.getKeyValues() : List.of();
        }

        @Override public int getItemIndex() {
            return ((YAMLSequence) getParent()).getItems().indexOf(this);
        }
    }

    private static final class SyntaxError extends Element implements PsiErrorElement {
        SyntaxError(Element parent, String kind, int start, int end) { super(parent, kind, start, end); }

        @Override public String getErrorDescription() {
            String kind = kindOf(this);
            return kind.startsWith("MISSING: ") ? "Missing " + kind.substring(9) : "Invalid YAML syntax";
        }
    }
}
