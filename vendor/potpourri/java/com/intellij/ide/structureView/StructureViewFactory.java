package com.intellij.ide.structureView;

import com.intellij.ide.structureView.impl.SwingStructureView;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.fileEditor.FileEditor;
import com.intellij.openapi.project.Project;
import java.util.concurrent.atomic.AtomicReference;

public abstract class StructureViewFactory {
    protected StructureViewFactory() {}

    public static StructureViewFactory getInstance(Project project) {
        return project.getService(SwingViewFactory.class);
    }

    public abstract StructureView createStructureView(FileEditor editor, StructureViewModel model, Project project);
    public abstract StructureView createStructureView(FileEditor editor, StructureViewModel model, Project project,
                                                      boolean showRoot);

    private static final class SwingViewFactory extends StructureViewFactory {
        private final Project owner;
        private SwingViewFactory(Project project) { owner = project; }

        @Override public StructureView createStructureView(FileEditor editor, StructureViewModel model, Project project) {
            return createStructureView(editor, model, project, true);
        }

        @Override public StructureView createStructureView(FileEditor editor, StructureViewModel model, Project project,
                                                           boolean showRoot) {
            if (project != owner || !com.intellij.openapi.roots.ProjectRootAccess.owns(project))
                throw new IllegalArgumentException("The structure view belongs to another or closed project");
            var application = ApplicationManager.getApplication();
            if (application.isDispatchThread()) return new SwingStructureView(editor, model, project, showRoot);
            var view = new AtomicReference<StructureView>();
            application.invokeAndWait(() -> view.set(new SwingStructureView(editor, model, project, showRoot)));
            return view.get();
        }
    }
}
