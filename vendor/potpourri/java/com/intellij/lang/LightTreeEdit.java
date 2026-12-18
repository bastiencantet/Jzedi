package com.intellij.lang;

import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.project.Project;
import com.intellij.psi.PsiDocumentManager;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import java.util.IdentityHashMap;
import java.util.Objects;

/**
 * Thread-local structure for an edit of one registered, in-memory language tab.
 * Readers on other threads keep seeing the committed parse. Linked nodes retain
 * their identity through a sequence of sibling operations, including empty nodes.
 */
public final class LightTreeEdit {
    private static final int MAX_NODES = 262_144;
    private static final int MAX_LENGTH = 1_048_576;
    private static final int MAX_DEPTH = 512;
    private static final ThreadLocal<Scope> CURRENT = new ThreadLocal<>();

    private static final class Scope {
        final Scope outer;
        final Project project;
        final Document document;
        LightTreeEdit edit;
        boolean publishing;

        Scope(Scope outer, Project project, Document document) {
            this.outer = outer;
            this.project = project;
            this.document = document;
        }

        void checkTarget(Project owner, Document target) {
            for (Scope scope = this; scope != null; scope = scope.outer) {
                if (scope.publishing || (scope.project != null && scope.project != owner)
                        || (scope.document != null && scope.document != target))
                    throw new IllegalStateException("The PSI edit targets another document or a closing command");
            }
        }

        void publish() {
            if (edit == null) return;
            var pending = edit;
            edit = null;
            publishing = true;
            try { pending.apply(); }
            finally { publishing = false; }
        }
    }

    /** Publish only after the operation completes normally, while write access is still held. */
    public static void run(Project project, Document document, Runnable operation) {
        var outer = CURRENT.get();
        if (outer != null && outer.edit != null) {
            if ((project != null && project != outer.edit.project)
                    || (document != null && document != outer.edit.document))
                throw new IllegalStateException("Finish the current PSI edit before switching documents");
            operation.run();
            return;
        }
        var scope = new Scope(outer, project, document);
        CURRENT.set(scope);
        try {
            operation.run();
            scope.publish();
        } finally {
            if (outer == null) CURRENT.remove();
            else CURRENT.set(outer);
        }
    }

    public static void flush(Project project, Document document) {
        var scope = CURRENT.get();
        if (scope != null && scope.edit != null && scope.edit.project == project && scope.edit.document == document)
            scope.publish();
    }

    private final Project project;
    private final PsiFile file;
    private final Document document;
    private final long stamp;
    private final String original;
    private final IdentityHashMap<ASTNode, Link> links = new IdentityHashMap<>();
    private final Link root;
    private int size;
    private String rendered;

    private LightTreeEdit(PsiFile file, Document document) {
        this.project = file.getProject();
        this.file = file;
        this.document = document;
        stamp = document.getModificationStamp();
        original = document.getText();
        size = original.length();
        root = capture(file.getNode(), false, 0);
        if (!text().equals(original))
            throw new IllegalStateException("The syntax tree does not cover the document exactly");
        checkRevision();
    }

    private static void requireWrite() {
        var app = ApplicationManager.getApplication();
        if (!app.isWriteAccessAllowed() || !app.isDispatchThread())
            throw new IllegalStateException("Editing PSI requires a write action on the dispatch thread");
    }

    private void checkRevision() {
        requireWrite();
        if (document.getModificationStamp() != stamp || PsiDocumentManager.writableLightDocument(file) != document)
            throw new IllegalStateException("The edited tab was changed, closed or made read-only");
    }

    private static LightTreeEdit target(PsiElement element) {
        var file = element.getContainingFile();
        var document = PsiDocumentManager.writableLightDocument(file);
        if (document == null) throw new UnsupportedOperationException("The PSI view is read only");
        requireWrite();
        var scope = CURRENT.get();
        if (scope == null) throw new IllegalStateException("Missing write scope");
        scope.checkTarget(file.getProject(), document);
        if (scope.edit == null) scope.edit = new LightTreeEdit(file, document);
        if (scope.edit.file != file || !element.isValid())
            throw new IllegalArgumentException("Expected a live element of the edited file");
        scope.edit.checkRevision();
        return scope.edit;
    }

    static Link link(ASTNode node) {
        var scope = CURRENT.get();
        return scope == null || scope.edit == null ? null : scope.edit.links.get(node);
    }

    public static ASTNode firstChild(ASTNode node, ASTNode fallback) {
        var link = link(node);
        return link == null ? fallback : nodeOf(link.first);
    }

    public static String rootText(ASTNode node, String fallback) {
        var link = link(node);
        return link == null ? fallback : link.text();
    }

    private static ASTNode nodeOf(Link link) { return link == null ? null : link.node; }

    final class Link {
        final ASTNode node;
        Link parent, first, last, previous, next;
        int from, to;

        Link(ASTNode node) {
            this.node = node;
            if (links.putIfAbsent(node, this) != null)
                throw new IllegalStateException("A syntax node appears more than once");
        }

        ASTNode parent() { return nodeOf(parent); }
        ASTNode last() { return nodeOf(last); }
        ASTNode previous() { return nodeOf(previous); }
        ASTNode next() { return nodeOf(next); }
        int start() { LightTreeEdit.this.text(); return from; }
        int length() { LightTreeEdit.this.text(); return to - from; }
        String text() { return LightTreeEdit.this.text().substring(from, to); }

        void insertBefore(Link child, Link anchor) {
            child.parent = this;
            child.previous = anchor == null ? last : anchor.previous;
            child.next = anchor;
            if (child.previous == null) first = child;
            else child.previous.next = child;
            if (anchor == null) last = child;
            else anchor.previous = child;
        }

        void detach() {
            if (previous == null) parent.first = next;
            else previous.next = next;
            if (next == null) parent.last = previous;
            else next.previous = previous;
            parent = previous = next = null;
        }

        void render(StringBuilder out) {
            from = out.length();
            if (node instanceof TokenTreeBuilder.Node token && token.leaf) {
                out.append(token.originalText());
            } else {
                for (var child = first; child != null; child = child.next) child.render(out);
            }
            to = out.length();
            if (to > MAX_LENGTH) throw new IllegalArgumentException("PSI edit exceeds the document size limit");
        }
    }

    private Link capture(ASTNode node, boolean copy, int depth) {
        if (depth > MAX_DEPTH || links.size() >= MAX_NODES)
            throw new IllegalArgumentException("PSI edit exceeds the syntax tree limits");
        if ((links.size() & 1023) == 0) ProgressManager.checkCanceled();
        if (node != file.getNode() && !(node instanceof TokenTreeBuilder.Node))
            throw new UnsupportedOperationException("Expected a parser-backed syntax node");
        var result = new Link(copy ? ((TokenTreeBuilder.Node) node).copyForEdit() : node);
        for (var child = node.getFirstChildNode(); child != null; child = child.getTreeNext())
            result.insertBefore(capture(child, copy, depth + 1), null);
        return result;
    }

    private String text() {
        if (rendered == null) {
            var out = new StringBuilder(size);
            root.render(out);
            if (out.length() != size) throw new IllegalStateException("Inconsistent edited PSI length");
            rendered = out.toString();
        }
        return rendered;
    }

    private Link require(PsiElement element) {
        var found = links.get(element.getNode());
        if (found == null || found.node.getPsi() != element)
            throw new IllegalArgumentException("Expected an element of this syntax tree");
        var ancestor = found;
        while (ancestor.parent != null) ancestor = ancestor.parent;
        if (ancestor != root) throw new IllegalArgumentException("The element was removed");
        return found;
    }

    public static PsiElement insert(PsiElement parent, PsiElement element, PsiElement anchor, boolean before) {
        var edit = target(parent);
        var owner = edit.require(parent);
        if (owner.node instanceof TokenTreeBuilder.Node token && token.leaf)
            throw new IllegalArgumentException("A token cannot contain child elements");
        var sibling = anchor == null ? null : edit.require(anchor);
        if (sibling != null && sibling.parent != owner)
            throw new IllegalArgumentException("The anchor is not a direct child");
        var position = before ? sibling : sibling == null ? owner.first : sibling.next;
        return edit.change(owner, position, null, Objects.requireNonNull(element));
    }

    public static PsiElement replace(PsiElement target, PsiElement replacement) {
        var edit = target(target);
        var old = edit.require(target);
        if (old.parent == null) throw new UnsupportedOperationException("Cannot replace a file root");
        return edit.change(old.parent, old, old, replacement);
    }

    public static void deleteRange(PsiElement parent, PsiElement start, PsiElement end) {
        var edit = target(parent);
        var owner = edit.require(parent);
        var first = edit.require(Objects.requireNonNull(start));
        var last = edit.require(Objects.requireNonNull(end));
        if (first.parent != owner || last.parent != owner)
            throw new IllegalArgumentException("The range must consist of direct children");
        int removedLength = 0;
        for (var child = first; ; child = child.next) {
            if (child == null) throw new IllegalArgumentException("Range endpoints are out of order");
            removedLength += child.length();
            if (child == last) break;
        }
        edit.checkRevision();
        var stop = last.next;
        for (var child = first; child != stop; ) {
            var next = child.next;
            child.detach();
            child = next;
        }
        edit.size -= removedLength;
        edit.rendered = null;
    }

    private PsiElement change(Link parent, Link before, Link removed, PsiElement donor) {
        int newSize = size - (removed == null ? 0 : removed.length());
        Link inserted = null;
        if (donor != null) {
            var source = donor.getContainingFile();
            if (source == null || !donor.isValid() || source.getProject() != project
                    || source.getViewProvider().getBaseLanguage() != file.getViewProvider().getBaseLanguage()
                    || !(donor.getNode() instanceof TokenTreeBuilder.Node token) || token.getPsi() != donor)
                throw new IllegalArgumentException("Expected a valid element of the same language and project");
            int length = donor.getTextLength();
            if (length < 0 || length > MAX_LENGTH - newSize)
                throw new IllegalArgumentException("PSI edit exceeds the document size limit");
            newSize += length;
            int depth = 1;
            for (var p = parent; p.parent != null; p = p.parent) depth++;
            inserted = capture(token, true, depth);
        }
        checkRevision();
        if (inserted != null) parent.insertBefore(inserted, before);
        if (removed != null) removed.detach();
        size = newSize;
        rendered = null;
        return inserted == null ? null : inserted.node.getPsi();
    }

    private void apply() {
        checkRevision();
        String next = text();
        if (next.equals(original)) return;
        int from = 0, oldEnd = original.length(), newEnd = next.length();
        while (from < oldEnd && from < newEnd && original.charAt(from) == next.charAt(from)) from++;
        while (oldEnd > from && newEnd > from && original.charAt(oldEnd - 1) == next.charAt(newEnd - 1)) {
            oldEnd--;
            newEnd--;
        }
        ProgressManager.checkCanceled();
        checkRevision();
        document.replaceString(from, oldEnd, next.substring(from, newEnd));
        PsiDocumentManager.getInstance(project).commitDocument(document);
    }
}
