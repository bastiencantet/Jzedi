package potpourri;

import com.intellij.openapi.Disposable;
import com.intellij.openapi.application.Application;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.progress.ProcessCanceledException;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.Disposer;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.AccessDeniedException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import javax.swing.SwingUtilities;

/** Holds plain dictionary data between an explicit host confirmation and a successful Settings commit. */
public final class SettingsDictionaryFiles {
    private static final int MAX_BYTES = 64 * 1024;
    private static final int MAX_FILES = 8;
    private static final ThreadLocal<SettingsDictionaryFiles> COMMITTED = new ThreadLocal<>();

    record Selection(Path file, BasicFileAttributes identity, List<String> words) {
        void verifyCurrent() throws IOException {
            if (!sameFile(identity, SettingsDictionaryFiles.identity(file)))
                throw new AccessDeniedException(file.toString());
        }
    }

    private final Project project;
    private final ClassLoader owner;
    private final Application application;
    private final Map<String, Selection> selected = new LinkedHashMap<>();
    private final Disposable disposal = this::revoke;
    private volatile boolean closed;
    private boolean prevalidated;

    SettingsDictionaryFiles(Project project) {
        this.project = Objects.requireNonNull(project);
        owner = WindowPool.pluginCallerLoader();
        application = ApplicationManager.getApplication();
        requireOwner();
        if (!Disposer.tryRegister(project, disposal)) throw new ProcessCanceledException();
    }

    /** Capture only the exact file returned by the trusted host. The window protocol runs this off the EDT. */
    static Selection prepare(Path file) throws IOException {
        var name = file.getFileName();
        if (name == null || !name.toString().endsWith(".dic"))
            throw new AccessDeniedException(file.toString());
        var identity = identity(file);
        byte[] bytes;
        try (var input = ActionFileAccess.openConfirmedFile(file)) {
            bytes = input.readNBytes(MAX_BYTES + 1);
        }
        if (bytes.length != identity.size() || !sameFile(identity, identity(file)))
            throw new AccessDeniedException(file.toString());
        String data = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString();
        var words = data.lines().map(String::strip).filter(word -> !word.isEmpty()).toList();
        if (words.isEmpty() || words.size() > 4096 || words.stream().anyMatch(word ->
                word.length() > 256 || !Character.isLetter(word.codePointAt(0))
                        || word.codePoints().anyMatch(cp -> !Character.isLetterOrDigit(cp)
                            && Character.getType(cp) != Character.NON_SPACING_MARK
                            && Character.getType(cp) != Character.COMBINING_SPACING_MARK
                            && cp != '\'' && cp != 0x2019 && cp != '-')))
            throw new IOException("Expected a bounded plain UTF-8 word list");
        return new Selection(file, identity, words);
    }

    synchronized void recordConfirmedFile(Selection selection) {
        requireDraft();
        String key = selection.file().toString();
        if (!selected.containsKey(key) && selected.size() >= MAX_FILES)
            throw new IllegalStateException("Too many approved dictionaries");
        selected.put(key, selection);
    }

    synchronized void reset() {
        requireDraft();
        selected.clear();
    }

    void close() {
        requireEdt();
        if (WindowPool.pluginCallerLoader() != owner) throw new ProcessCanceledException();
        if (closed) return;
        revoke();
        Disposer.dispose(disposal);
    }

    private synchronized void revoke() {
        closed = true;
        selected.clear();
    }

    /** Invoke only after the settings host has both applied and saved the verified configuration. */
    void afterSuccessfulApply(Runnable reload) {
        deliver(null, reload);
    }

    /** The window has reverified this exact snapshot off the EDT since Apply was clicked. */
    void afterSuccessfulApply(Selection verified, Runnable reload) {
        deliver(Objects.requireNonNull(verified), reload);
    }

    private void deliver(Selection verified, Runnable reload) {
        requireDraft();
        if (verified != null && (selected.size() != 1 || selected.get(verified.file().toString()) != verified))
            throw new SecurityException("The selected dictionary changed before Apply");
        prevalidated = verified != null;
        COMMITTED.set(this);
        try {
            reload.run();
        } finally {
            COMMITTED.remove();
            close();
        }
    }

    /** The SDK loader can only consume a selected file during the owning host's commit delivery. */
    public static List<String> consume(Project project, String path) {
        var scope = COMMITTED.get();
        if (scope == null || scope.project != project)
            throw new SecurityException("No verified dictionary selection for this project");
        return scope.take(path);
    }

    private synchronized List<String> take(String path) {
        requireOwner();
        var entry = selected.remove(path);
        if (entry == null) throw new SecurityException("No verified selection for this dictionary");
        try {
            if (!prevalidated) entry.verifyCurrent();
        } catch (IOException failure) {
            throw new SecurityException("The selected dictionary is no longer the approved file", failure);
        }
        return entry.words();
    }

    private static BasicFileAttributes identity(Path path) throws IOException {
        if (!path.isAbsolute() || !path.equals(path.normalize()) || !path.equals(path.toRealPath()))
            throw new AccessDeniedException(path.toString());
        var attributes = Files.readAttributes(path, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
        if (!attributes.isRegularFile() || attributes.fileKey() == null || attributes.size() > MAX_BYTES)
            throw new AccessDeniedException(path.toString());
        return attributes;
    }

    private static boolean sameFile(BasicFileAttributes first, BasicFileAttributes second) {
        return first.fileKey().equals(second.fileKey()) && first.size() == second.size()
                && first.lastModifiedTime().equals(second.lastModifiedTime())
                && first.creationTime().equals(second.creationTime());
    }

    private void requireDraft() {
        requireOwner();
        if (COMMITTED.get() != null) throw new IllegalStateException("A dictionary commit is already in progress");
    }

    private void requireOwner() {
        requireEdt();
        var window = WindowPool.windowOwnerOf(owner);
        if (closed || project.isDisposed() || application.isDisposed() || WindowPool.pluginCallerLoader() != owner
                || (window != null && WindowPool.windowProjectOf(window) != project))
            throw new ProcessCanceledException();
    }

    private static void requireEdt() {
        if (!SwingUtilities.isEventDispatchThread())
            throw new IllegalStateException("Dictionary selection requires the Swing event dispatch thread");
    }
}
