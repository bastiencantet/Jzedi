package potpourri;

import com.intellij.openapi.actionSystem.DataContext;
import com.intellij.openapi.editor.*;
import com.intellij.openapi.editor.colors.EditorColorsScheme;
import com.intellij.openapi.editor.ex.DocumentEx;
import com.intellij.openapi.editor.ex.EditorEx;
import com.intellij.openapi.editor.ex.ScrollingModelEx;
import com.intellij.openapi.fileEditor.FileDocumentManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.UserDataHolderBase;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.openapi.vfs.VirtualFileManager;
import com.intellij.openapi.vfs.VirtualFileSystem;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.*;

final class EditorSnapshot extends UserDataHolderBase implements EditorEx, DataContext {
    private javax.swing.JComponent contentComponent;
    private EditorColorsScheme colorsScheme;
    private volatile boolean detached;
    private volatile boolean rendererMode;
    private volatile boolean viewer;

    @Override public boolean isViewer() { return !writable || viewer || rendererMode; }
    @Override public boolean isRendererMode() { return rendererMode; }
    @Override public void setRendererMode(boolean value) { rendererMode = value; }
    @Override public void setViewer(boolean value) {
        if (!writable && !value) throw new UnsupportedOperationException("The snapshot is read-only");
        viewer = value;
    }

    @Override public EditorColorsScheme getColorsScheme() {
        return colorsScheme == null ? EditorEx.super.getColorsScheme() : colorsScheme;
    }
    @Override public void setColorsScheme(EditorColorsScheme value) {
        colorsScheme = Objects.requireNonNull(value);
        com.intellij.openapi.editor.impl.EditorHighlighterSupport.colorsChanged(this, value);
    }
    private final EditorSettings settings = new com.intellij.openapi.editor.impl.PreviewSettings();
    public EditorSettings getSettings() { return settings; }
    public javax.swing.JComponent getContentComponent() {
        if (contentComponent == null) contentComponent = new javax.swing.JPanel();
        return contentComponent;
    }
    private Snapshot file;
    private final String originalText;
    private final Project project;
    private final TextDocument document;
    private final boolean writable;
    private List<Caret> carets;
    private Caret primary;
    private final int[] originalAnchors, originalHeads;
    private final int originalPrimary;
    private final CaretModel caretModel = new CaretModel() {
        private Caret current;
        public Caret getCurrentCaret() { return current == null || !current.isValid() ? primary : current; }
        public boolean removeCaret(Caret caret) {
            if (carets.size() == 1 || !carets.contains(caret)) return false;
            var remaining = new ArrayList<>(carets);
            remaining.remove(caret);
            if (primary == caret) primary = remaining.get(remaining.size() - 1);
            carets = List.copyOf(remaining);
            caret.dispose();
            return true;
        }
        public void setCaretsAndSelections(List<? extends CaretState> states, boolean updateSystemSelection) {
            if (states.isEmpty() || states.size() > getMaxCaretCount())
                throw new IllegalArgumentException("Expected 1 to 4096 carets");
            var next = new ArrayList<Caret>(states.size());
            int primaryIndex = states.size() == carets.size() ? carets.indexOf(primary) : states.size() - 1;
            for (var state : states) {
                var old = next.size() < carets.size() ? carets.get(next.size()) : null;
                int head = state.getCaretPosition() == null ? (old == null ? 0 : old.getOffset())
                    : logicalPositionToOffset(state.getCaretPosition());
                int anchor = head;
                if (state.getSelectionStart() != null && state.getSelectionEnd() != null) {
                    int start = logicalPositionToOffset(state.getSelectionStart());
                    int end = logicalPositionToOffset(state.getSelectionEnd());
                    if (start != end) {
                        anchor = head == start ? end : start;
                        head = head == start ? start : end;
                    }
                } else if (old != null && old.hasSelection() && state.getCaretPosition() == null) {
                    anchor = old.getLeadSelectionOffset();
                }
                checkPosition(anchor);
                checkPosition(head);
                next.add(new Position(anchor, head));
            }
            primary = next.get(primaryIndex);
            // Occurrence handlers can include the original range in the matches.
            var unique = new LinkedHashMap<Long, Caret>();
            for (var candidate : next) {
                long key = ((long)candidate.getSelectionStart() << 32) | candidate.getSelectionEnd();
                if (candidate == primary) unique.put(key, candidate);
                else unique.putIfAbsent(key, candidate);
            }
            next.clear();
            next.addAll(unique.values());
            next.sort(Comparator.comparingInt(Caret::getOffset));
            carets.forEach(Caret::dispose);
            carets = List.copyOf(next);
        }
        public void runForEachCaret(CaretAction action, boolean reverse) {
            var previous = current;
            try {
                var original = carets;
                for (int i = 0; i < original.size(); i++) {
                    current = original.get(reverse ? original.size()-1-i : i);
                    if (!current.isValid()) continue;
                    action.perform(current);
                }
            } finally { current = previous; }
        }
        public Caret getPrimaryCaret() { return primary; }
        public List<Caret> getAllCarets() { return carets; }
    };
    private final SelectionModel selection = () -> this;

    EditorSnapshot(Snapshot file, Project project, String path, int[] anchors, int[] heads, int primaryIndex, boolean writable) {
        this(file, project, path, anchors, heads, primaryIndex, writable, null);
    }

    EditorSnapshot(Snapshot file, Project project, String path, int[] anchors, int[] heads, int primaryIndex, boolean writable, com.intellij.openapi.fileTypes.FileType declaredType) {
        this.file = file;
        originalText = file.source;
        this.writable = writable;
        this.project = project;
        document = new TextDocument(file.source);
        if (!path.isEmpty()) {
            file.virtualFile = new VirtualFile() {
                public String getPath() { return path; }
                @Override public com.intellij.openapi.fileTypes.FileType getFileType() {
                    return declaredType == null ? super.getFileType() : declaredType;
                }
                @Override public VirtualFileSystem getFileSystem() { return VirtualFileSystem.inMemory(); }
                @Override public VirtualFile getParent() {
                    if (detached) return null;
                    var local = toNioPath().normalize();
                    var parent = local.isAbsolute() ? local.getParent() : null;
                    return parent == null ? null : VirtualFileManager.getInstance().findFileByNioPath(parent);
                }
                @Override public ByteArrayInputStream getInputStream() {
                    return new ByteArrayInputStream(document.getText().getBytes(StandardCharsets.UTF_8));
                }
                @Override public long getModificationStamp() { return document.getModificationStamp(); }
                @Override public boolean isValid() { return !detached; }
            };
        }
        file.document = document;
        file.project = project;
        var positions = new ArrayList<Caret>();
        for (int i = 0; i < heads.length; i++) {
            Objects.checkIndex(anchors[i], file.source.length() + 1);
            Objects.checkIndex(heads[i], file.source.length() + 1);
            positions.add(new Position(anchors[i], heads[i]));
        }
        primary = positions.get(primaryIndex);
        positions.sort(Comparator.comparingInt(Caret::getOffset));
        carets = List.copyOf(positions);
        originalAnchors = carets.stream().mapToInt(Caret::getLeadSelectionOffset).toArray();
        originalHeads = carets.stream().mapToInt(Caret::getOffset).toArray();
        originalPrimary = carets.indexOf(primary);
        FileDocumentManager.attach(document, file.virtualFile);
        com.intellij.psi.PsiDocumentManager.attach(project, document, () -> this.file, this::refreshSnapshot);
    }

    @Override public DocumentEx getDocument() { return document; }
    void detach() {
        detached = true;
        com.intellij.codeInsight.lookup.LookupManager.editorReleased(this);
        com.intellij.codeInsight.template.impl.TemplateManagerImpl.editorReleased(this);
        com.intellij.openapi.editor.impl.EditorHighlighterSupport.release(this);
        com.intellij.psi.PsiDocumentManager.detach(project, document);
        FileDocumentManager.detach(document);
        com.intellij.openapi.editor.impl.DocumentRanges.close(document);
        file.valid = false;
    }

    @Override public boolean isDisposed() { return detached; }
    public Project getProject() { return project; }
    public VirtualFile getVirtualFile() { return file.virtualFile; }
    public CaretModel getCaretModel() { return caretModel; }
    public SelectionModel getSelectionModel() { return selection; }
    // Zed reveals the final selection when applying the action. This worker has no viewport.
    private final ScrollingModelEx scrolling = new ScrollingModelEx() {
        public void scrollToCaret(ScrollType type) { Objects.requireNonNull(type); }
        public java.awt.Rectangle getVisibleArea() { return new java.awt.Rectangle(); }
        public int getVerticalScrollOffset() { return 0; }
        public void scrollVertically(int offset) {
            throw new UnsupportedOperationException("The snapshot has no viewport");
        }
        public void addVisibleAreaListener(com.intellij.openapi.editor.event.VisibleAreaListener listener) {
            throw new UnsupportedOperationException("The snapshot has no viewport");
        }
        public void disableAnimation() { /* No viewport to animate. */ }
        public void enableAnimation() { /* No viewport to animate. */ }
    };
    @Override public ScrollingModelEx getScrollingModel() { return scrolling; }

    public Object getData(String name) {
        return switch (name) {
            case "project" -> project;
            case "editor", "host.editor", "editor.even.if.inactive" -> this;
            case "caret" -> primary;
            case "virtualFile" -> file.virtualFile;
            case "virtualFileArray" -> file.virtualFile == null ? null : new VirtualFile[]{file.virtualFile};
            case "psi.File" -> !file.valid ? null : file;
            case "psi.Element" -> !file.valid ? null : file.findElementAt(primary.getOffset());
            default -> null;
        };
    }

    private final class Position extends UserDataHolderBase implements Caret {
        int anchor, head;
        boolean disposed;
        Position(int anchor, int head) { this.anchor = anchor; this.head = head; }
        public Editor getEditor() { return EditorSnapshot.this; }
        public int getOffset() { return head; }
        public int getLeadSelectionOffset() { return anchor; }
        public void setSelection(int start, int end) {
            checkPosition(start);
            checkPosition(end);
            anchor = start;
            head = end;
        }
        public void moveToOffset(int offset) { setSelection(offset, offset); }
        public void removeSelection() { anchor = head; }
        void shift(int start, int end, int length) {
            if (start == end && anchor != head) {
                // Inserting at either boundary leaves the original selected text intact.
                int lower = Math.min(anchor, head);
                if (start <= lower) {
                    anchor += length;
                    head += length;
                } else if (start < Math.max(anchor, head)) {
                    if (anchor > head) anchor += length;
                    else head += length;
                }
                return;
            }
            boolean forward = anchor < head;
            boolean empty = anchor == head;
            anchor = remap(anchor, start, end, length, !forward);
            head = remap(head, start, end, length, forward || empty);
        }
        public void dispose() { disposed = true; }
        public boolean isValid() { return !disposed; }
    }

    private static int remap(int offset, int start, int end, int length, boolean right) {
        if (offset < start) return offset;
        if (offset > end) return offset + length - (end - start);
        if (start != end && offset == end) return start + length;
        if (start != end && offset == start) return start;
        return right ? start + length : start;
    }

    private void checkPosition(int index) {
        String text = document.text;
        Objects.checkIndex(index, text.length() + 1);
        if (index > 0 && index < text.length() && Character.isLowSurrogate(text.charAt(index)))
            throw new IllegalArgumentException("Position splits a surrogate pair");
    }

    private boolean selectionsChanged() {
        if (carets.size() != originalHeads.length || carets.indexOf(primary) != originalPrimary) return true;
        for (int i = 0; i < carets.size(); i++) {
            var caret = carets.get(i);
            if (caret.getLeadSelectionOffset() != originalAnchors[i] || caret.getOffset() != originalHeads[i]) return true;
        }
        return false;
    }

    void writeChanges(java.io.DataOutputStream out) throws java.io.IOException {
        if (!writable || (!changed() && !selectionsChanged())) return;
        byte[] bytes = document.text.getBytes(java.nio.charset.StandardCharsets.UTF_8);
        if (bytes.length > 1048576) throw new java.io.IOException("Edited document exceeds 1 MiB");
        out.writeByte(5);
        out.writeInt(bytes.length);
        out.write(bytes);
        out.writeInt(carets.size());
        out.writeInt(carets.indexOf(primary));
        for (Caret caret : carets) {
            out.writeInt(caret.getLeadSelectionOffset());
            out.writeInt(caret.getOffset());
        }
    }

    boolean canRefreshTypingPsi() { return !detached && (file instanceof XmlSnapshot || file.getChildren().length == 0); }

    private void refreshSnapshot() {
        if (!javax.swing.SwingUtilities.isEventDispatchThread())
            throw new IllegalStateException("Commit must run on the action thread");
        if (!canRefreshTypingPsi()) throw new UnsupportedOperationException("Reparsing requires a new editor snapshot");
        Snapshot next = Snapshot.create(file.name, document.text, file.getLanguage());
        next.document = document;
        next.project = project;
        next.virtualFile = file.virtualFile;
        file = next;
    }

    boolean changed() { return !document.text.equals(originalText); }

    private final class TextDocument extends UserDataHolderBase implements DocumentEx {
        private final com.intellij.openapi.application.Application owner =
                com.intellij.openapi.application.ApplicationManager.getApplication();
        private volatile String text;
        private int[] starts;
        private int operations;
        private volatile long revision;
        TextDocument(String text) { this.text = text; }
        @Override public long getModificationStamp() { return revision; }
        public boolean isWritable() { return !detached && !isViewer(); }
        public void replaceString(int from, int to, CharSequence content) {
            if (!isWritable()) throw new UnsupportedOperationException("The editor snapshot is read-only");
            if (!javax.swing.SwingUtilities.isEventDispatchThread())
                throw new IllegalStateException("Document edits must run on the action thread");
            Objects.checkFromToIndex(from, to, text.length());
            checkPosition(from);
            checkPosition(to);
            String inserted = content.toString().replace("\r\n", "\n").replace('\r', '\n');
            if (++operations > 16384 || inserted.length() > 1048576 - (text.length() - (to - from)))
                throw new IllegalArgumentException("Document edit exceeds bridge limits");
            if (!java.nio.charset.StandardCharsets.UTF_8.newEncoder().canEncode(inserted))
                throw new IllegalArgumentException("Invalid Unicode in document edit");
            if (inserted.length() == to - from && text.startsWith(inserted, from)) return;
            com.intellij.openapi.editor.impl.EditorDocumentEvents.edit(owner, this, from, text.substring(from, to), inserted, () -> {
                file.valid = false;
                text = text.substring(0, from) + inserted + text.substring(to);
                revision++;
                starts = null;
                for (var caret : carets) ((Position)caret).shift(from, to, inserted.length());
                return null;
            });
        }
        public void insertString(int at, CharSequence value) { replaceString(at, at, value); }
        public void deleteString(int from, int to) { replaceString(from, to, ""); }
        public void setText(CharSequence value) { replaceString(0, text.length(), value); }
        private void indexLines() {
            if (starts != null) return;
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
        public int getLineCount() { indexLines(); return starts.length; }
        public int getLineNumber(int offset) { indexLines();
            Objects.checkIndex(offset, text.length()+1);
            int i = Arrays.binarySearch(starts, offset);
            return i < 0 ? -i-2 : i;
        }
        public int getLineStartOffset(int line) { indexLines(); return starts[line]; }
        public int getLineSeparatorLength(int line) { indexLines();
            Objects.checkIndex(line, starts.length);
            if (line+1 == starts.length) return 0;
            int next = starts[line+1];
            return next >= 2 && text.charAt(next-2) == '\r' && text.charAt(next-1) == '\n' ? 2 : 1;
        }
        public int getLineEndOffset(int line) { indexLines();
            Objects.checkIndex(line, starts.length);
            return line+1 == starts.length ? text.length() : starts[line+1] - getLineSeparatorLength(line);
        }
    }
}
