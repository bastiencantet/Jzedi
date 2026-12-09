package potpourri;

import com.intellij.openapi.actionSystem.DataContext;
import com.intellij.openapi.editor.*;
import com.intellij.openapi.fileEditor.FileDocumentManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.UserDataHolderBase;
import com.intellij.openapi.vfs.VirtualFile;
import java.util.*;

final class EditorSnapshot extends UserDataHolderBase implements Editor, DataContext {
    private final Snapshot file;
    private final Project project;
    private final Document document;
    private final List<Caret> carets;
    private final Caret primary;
    private final CaretModel caretModel = new CaretModel() {
        private Caret current;
        public Caret getCurrentCaret() { return current == null ? primary : current; }
        public void runForEachCaret(CaretAction action, boolean reverse) {
            var previous = current;
            try {
                for (int i = 0; i < carets.size(); i++) {
                    current = carets.get(reverse ? carets.size()-1-i : i);
                    action.perform(current);
                }
            } finally { current = previous; }
        }
        public Caret getPrimaryCaret() { return primary; }
        public List<Caret> getAllCarets() { return carets; }
    };
    private final SelectionModel selection = () -> this;

    EditorSnapshot(Snapshot file, Project project, String path, int[] anchors, int[] heads, int primaryIndex) {
        this.file = file;
        this.project = project;
        document = new TextDocument(file.source);
        if (!path.isEmpty()) {
            file.virtualFile = new VirtualFile() {
                public String getPath() { return path; }
            };
        }
        FileDocumentManager.attach(document, file.virtualFile);
        var positions = new ArrayList<Caret>();
        for (int i = 0; i < heads.length; i++) {
            Objects.checkIndex(anchors[i], file.source.length() + 1);
            Objects.checkIndex(heads[i], file.source.length() + 1);
            positions.add(new Position(anchors[i], heads[i]));
        }
        primary = positions.get(primaryIndex);
        positions.sort(Comparator.comparingInt(Caret::getOffset));
        carets = List.copyOf(positions);
    }

    public Document getDocument() { return document; }
    public Project getProject() { return project; }
    public VirtualFile getVirtualFile() { return file.virtualFile; }
    public CaretModel getCaretModel() { return caretModel; }
    public SelectionModel getSelectionModel() { return selection; }

    public Object getData(String name) {
        return switch (name) {
            case "project" -> project;
            case "editor", "host.editor", "editor.even.if.inactive" -> this;
            case "caret" -> primary;
            case "virtualFile" -> file.virtualFile;
            case "virtualFileArray" -> file.virtualFile == null ? null : new VirtualFile[]{file.virtualFile};
            case "psi.File" -> file;
            case "psi.Element" -> file.findElementAt(primary.getOffset());
            default -> null;
        };
    }

    private final class Position extends UserDataHolderBase implements Caret {
        final int anchor, head;
        boolean disposed;
        Position(int anchor, int head) { this.anchor = anchor; this.head = head; }
        public Editor getEditor() { return EditorSnapshot.this; }
        public int getOffset() { return head; }
        public int getLeadSelectionOffset() { return anchor; }
        public void dispose() { disposed = true; }
        public boolean isValid() { return !disposed; }
    }

    private static final class TextDocument extends UserDataHolderBase implements Document {
        private final String text;
        private final int[] starts;
        TextDocument(String text) {
            this.text = text;
            int[] offsets = new int[32];
            int lines = 1;
            for (int i = 0; i < text.length(); i++) {
                char c = text.charAt(i);
                if (c != '\n' && c != '\r') continue;
                if (c == '\r' && i+1 < text.length() && text.charAt(i+1) == '\n') i++;
                if (lines == offsets.length) offsets = Arrays.copyOf(offsets, lines * 2);
                offsets[lines++] = i + 1;
            }
            starts = Arrays.copyOf(offsets, lines);
        }
        public String getText() { return text; }
        public int getLineCount() { return starts.length; }
        public int getLineNumber(int offset) {
            Objects.checkIndex(offset, text.length()+1);
            int i = Arrays.binarySearch(starts, offset);
            return i < 0 ? -i-2 : i;
        }
        public int getLineStartOffset(int line) { return starts[line]; }
        public int getLineSeparatorLength(int line) {
            Objects.checkIndex(line, starts.length);
            if (line+1 == starts.length) return 0;
            int next = starts[line+1];
            return next >= 2 && text.charAt(next-2) == '\r' && text.charAt(next-1) == '\n' ? 2 : 1;
        }
        public int getLineEndOffset(int line) {
            Objects.checkIndex(line, starts.length);
            return line+1 == starts.length ? text.length() : starts[line+1] - getLineSeparatorLength(line);
        }
    }
}
