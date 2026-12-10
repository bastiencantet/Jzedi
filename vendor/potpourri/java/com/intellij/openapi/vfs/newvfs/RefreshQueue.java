package com.intellij.openapi.vfs.newvfs;

import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.application.ModalityState;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.openapi.vfs.VirtualFileManager;
import java.util.Collection;
import java.util.List;

public final class RefreshQueue {
    public static RefreshQueue getInstance() {
        return ApplicationManager.getApplication().getService(RefreshQueue.class);
    }

    public void refresh(boolean asynchronous, boolean recursive, Runnable finished,
                        ModalityState modality, Collection<? extends VirtualFile> files) {
        var manager = VirtualFileManager.getInstance();
        var roots = List.copyOf(files);
        var loader = Thread.currentThread().getContextClassLoader();
        Runnable task = () -> {
            var thread = Thread.currentThread();
            var previous = thread.getContextClassLoader();
            try {
                thread.setContextClassLoader(loader);
                for (var file : roots) {
                    if (file.isInLocalFileSystem()) manager.findFileByNioPath(file.toNioPath());
                }
                if (finished != null) finished.run();
            } finally {
                thread.setContextClassLoader(previous);
            }
        };
        if (asynchronous) javax.swing.SwingUtilities.invokeLater(task);
        else task.run();
    }
}
