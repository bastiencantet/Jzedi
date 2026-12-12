package com.intellij.openapi.fileEditor;

import com.intellij.openapi.application.CoroutinesKt;
import com.intellij.openapi.application.ReadAction;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.project.DumbAware;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.VirtualFile;
import kotlin.coroutines.Continuation;
import kotlinx.coroutines.BuildersKt;
import kotlinx.coroutines.CoroutineScope;
import kotlinx.coroutines.Dispatchers;

public interface AsyncFileEditorProvider extends FileEditorProvider, DumbAware {
    default Builder createEditorAsync(Project project, VirtualFile file) {
        throw new IllegalStateException("The asynchronous provider did not supply a builder");
    }

    default Object createFileEditor(Project project, VirtualFile file, Document document, CoroutineScope scope,
                                    Continuation<? super FileEditor> continuation) {
        var builder = ReadAction.compute(() -> createEditorAsync(project, file));
        return BuildersKt.withContext(CoroutinesKt.getEDT(Dispatchers.INSTANCE),
            (current, resumed) -> builder.build(), continuation);
    }

    abstract class Builder {
        public abstract FileEditor build();
    }
}
