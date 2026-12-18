package potpourri;

import com.intellij.lang.Language;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.fileTypes.FileTypeRegistry;
import com.intellij.openapi.fileTypes.LanguageFileType;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.PsiFile;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;

public final class DiskSnapshot {
    private static final int MAX_FILE_BYTES = 64 * 1024;

    private DiskSnapshot() {}

    public static Document document(PsiFile file, Project project) {
        if (!(file instanceof Snapshot snapshot) || !snapshot.diskBacked || snapshot.project != project
                || !snapshot.isValid() || !snapshot.isPhysical()) return null;
        synchronized (snapshot) {
            if (snapshot.document == null) snapshot.document = new ReadOnlyDocument(snapshot);
            return snapshot.document;
        }
    }

    public static PsiFile file(Document document, Project project) {
        if (!(document instanceof ReadOnlyDocument disk)) return null;
        Snapshot snapshot = disk.snapshot;
        return snapshot.project == project && snapshot.isValid() && snapshot.isPhysical() ? snapshot : null;
    }

    private static final class ReadOnlyDocument extends com.intellij.openapi.editor.impl.DocumentImpl {
        private final Snapshot snapshot;
        private ReadOnlyDocument(Snapshot snapshot) {
            super(snapshot.source);
            this.snapshot = snapshot;
        }
        @Override public boolean isWritable() { return false; }
        @Override public void replaceString(int from, int to, CharSequence content) {
            // PreviewDocument initializes the model via setText in its constructor.
            if (snapshot != null) throw new UnsupportedOperationException("The file snapshot is read only");
            super.replaceString(from, to, content);
        }
    }

    public static boolean permitsDirectory(Project project, VirtualFile file) {
        if (file == null || !file.isDirectory() || !WindowPool.permitsDiskSnapshot(project)
                || com.intellij.openapi.module.ModuleUtil.findModuleForFile(file, project) == null) return false;
        if (!ActionFileAccess.hasActionContext()) return true;
        if (!ActionQueue.ownsReadProject(project)) return false;
        try {
            ActionFileAccess.checkLookup(file.toNioPath());
            return true;
        } catch (IOException denied) {
            return false;
        }
    }

    public static PsiFile read(Project project, VirtualFile file) {
        if (!WindowPool.permitsDiskSnapshot(project) || project.isDisposed()
                || !file.isInLocalFileSystem() || !file.isValid()) return null;
        boolean action = ActionFileAccess.hasActionContext();
        if (action ? !ActionQueue.ownsReadProject(project) : project.getBasePath() == null) return null;
        try {
            byte[] data;
            try (var stream = action ? ActionFileAccess.openPreview(file) : openProjectFile(project, file)) {
                if (stream == null) return null;
                data = stream.readNBytes(MAX_FILE_BYTES + 1);
            }
            if (data.length > MAX_FILE_BYTES) return null;
            String text = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(data)).toString();
            if (text.indexOf(0) >= 0) return null;
            var type = FileTypeRegistry.getInstance().getFileTypeByFile(file);
            var language = type instanceof LanguageFileType languageType ? languageType.getLanguage() : Language.ANY;
            Snapshot snapshot = Snapshot.create(file.getName(), text.replace("\r\n", "\n").replace('\r', '\n'), language);
            snapshot.diskBacked = true;
            snapshot.project = project;
            snapshot.virtualFile = file;
            if (snapshot instanceof YamlSnapshot yaml) {
                var documents = DiskYamlTree.read(snapshot.source, WindowPool.pluginCallerLoader());
                if (documents != null) yaml.loadDiskDocuments(documents);
            }
            return snapshot;
        } catch (IOException | UnsupportedOperationException failure) {
            return null;
        }
    }

    private static java.io.InputStream openProjectFile(Project project, VirtualFile file) throws IOException {
        Path root = Path.of(project.getBasePath()).toRealPath();
        Path path = file.toNioPath().normalize();
        if (path.getFileSystem() != root.getFileSystem() || !path.isAbsolute() || !path.startsWith(root)
                || !Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS) || !path.equals(path.toRealPath())) return null;
        return Files.newInputStream(path, LinkOption.NOFOLLOW_LINKS);
    }
}
