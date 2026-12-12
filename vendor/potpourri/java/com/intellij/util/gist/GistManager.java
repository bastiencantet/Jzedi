package com.intellij.util.gist;

import com.intellij.openapi.Disposable;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.PsiFile;
import com.intellij.util.NullableFunction;
import com.intellij.util.io.DataExternalizer;
import java.util.LinkedHashMap;
import java.util.Objects;
import java.util.function.Supplier;

public abstract class GistManager {
    public static GistManager getInstance() {
        return ApplicationManager.getApplication().getService(Local.class);
    }

    public abstract <Data> VirtualFileGist<Data> newVirtualFileGist(
            String id, int version, DataExternalizer<Data> externalizer, VirtualFileGist.GistCalculator<Data> calculator);
    public abstract <Data> PsiFileGist<Data> newPsiFileGist(
            String id, int version, DataExternalizer<Data> externalizer, NullableFunction<? super PsiFile, ? extends Data> calculator);
    public abstract void invalidateData();
    public abstract void invalidateData(VirtualFile file);

    // Gists belong to the plugin application. Never reuse data across project or file instances.
    private record Key(Object registration, Project project, Object file, VirtualFile physical) {
        @Override public boolean equals(Object other) {
            return other instanceof Key key && registration == key.registration
                    && project == key.project && file == key.file;
        }

        @Override public int hashCode() {
            return 31 * (31 * System.identityHashCode(registration) + System.identityHashCode(project))
                    + System.identityHashCode(file);
        }
    }

    private record Value(long stamp, Object data) {}

    private static final class Local extends GistManager implements Disposable {
        private final LinkedHashMap<Key, Value> recent = new LinkedHashMap<>(32, 0.75f, true);
        private long generation;
        private boolean disposed;

        @Override public <Data> VirtualFileGist<Data> newVirtualFileGist(
                String id, int version, DataExternalizer<Data> externalizer, VirtualFileGist.GistCalculator<Data> calculator) {
            Objects.requireNonNull(id);
            Objects.requireNonNull(externalizer);
            Objects.requireNonNull(calculator);
            return new VirtualFileGist<>() {
                public Data getFileData(Project project, VirtualFile file) {
                    if (!usable(project, file)) return null;
                    return compute(new Key(this, project, file, file), file.getModificationStamp(),
                            () -> calculator.calcData(project, file));
                }
                public Supplier<Data> getUpToDateOrNull(Project project, VirtualFile file) {
                    if (!usable(project, file)) return null;
                    return lookup(new Key(this, project, file, file), file.getModificationStamp());
                }
            };
        }

        @Override public <Data> PsiFileGist<Data> newPsiFileGist(
                String id, int version, DataExternalizer<Data> externalizer, NullableFunction<? super PsiFile, ? extends Data> calculator) {
            Objects.requireNonNull(id);
            Objects.requireNonNull(externalizer);
            Objects.requireNonNull(calculator);
            Object registration = new Object();
            return file -> {
                if (!file.isValid()) return null;
                Project project = file.getProject();
                if (project != null && project.isDisposed()) return null;
                return compute(new Key(registration, project, file, file.getVirtualFile()),
                        file.getModificationStamp(), () -> calculator.fun(file));
            };
        }

        private boolean usable(Project project, VirtualFile file) {
            return (project == null || !project.isDisposed()) && file.isValid() && !file.isDirectory();
        }

        @SuppressWarnings("unchecked")
        private synchronized <Data> Supplier<Data> lookup(Key key, long stamp) {
            Value value = recent.get(key);
            if (value == null || value.stamp() != stamp) return null;
            return () -> (Data)value.data();
        }

        private <Data> Data compute(Key key, long stamp, Supplier<Data> calculator) {
            long before;
            synchronized (this) {
                if (disposed) return null;
                Supplier<Data> hit = lookup(key, stamp);
                if (hit != null) return hit.get();
                before = generation;
            }
            // Plugin code can request another gist or invalidate this file while running.
            Data data = calculator.get();
            synchronized (this) {
                if (!disposed && generation == before) {
                    recent.put(key, new Value(stamp, data));
                    if (recent.size() > 32) recent.remove(recent.keySet().iterator().next());
                }
            }
            return data;
        }

        @Override public synchronized void invalidateData() {
            generation++;
            recent.clear();
        }

        @Override public synchronized void invalidateData(VirtualFile file) {
            generation++;
            recent.keySet().removeIf(key -> key.physical() == file);
        }

        @Override public synchronized void dispose() {
            disposed = true;
            invalidateData();
        }
    }
}
