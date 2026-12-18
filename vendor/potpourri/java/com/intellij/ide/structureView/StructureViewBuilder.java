package com.intellij.ide.structureView;

import com.intellij.lang.LanguageStructureViewBuilder;
import com.intellij.openapi.extensions.ExtensionPointName;
import com.intellij.openapi.fileEditor.FileEditor;
import com.intellij.openapi.project.Project;
import com.intellij.psi.PsiManager;
import kotlin.coroutines.Continuation;
import kotlin.jvm.internal.DefaultConstructorMarker;

public interface StructureViewBuilder {
    Companion Companion = new Companion(null);
    ExtensionPointName<?> EP_NAME = ExtensionPointName.create("com.intellij.fileType.structureViewBuilder");
    StructureViewBuilderProvider PROVIDER = (type, file, project) -> {
        if (file == null || project == null || project.isDisposed()) return null;
        var psi = PsiManager.getInstance(project).findFile(file);
        return psi == null ? null : LanguageStructureViewBuilder.getInstance().getStructureViewBuilder(psi);
    };

    StructureView createStructureView(FileEditor editor, Project project);
    default Object createStructureViewSuspend(FileEditor editor, Project project, Continuation<? super StructureView> continuation) {
        return createStructureView(editor, project);
    }

    static Object createStructureViewSuspend$suspendImpl(StructureViewBuilder builder, FileEditor editor, Project project,
                                                           Continuation<? super StructureView> continuation) {
        return builder.createStructureView(editor, project);
    }

    static StructureViewBuilderProvider getProvider() { return PROVIDER; }

    final class Companion {
        public Companion(DefaultConstructorMarker marker) {}
        public StructureViewBuilderProvider getProvider() { return PROVIDER; }
    }
}
