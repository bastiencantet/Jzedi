package com.intellij.codeInspection;

import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.command.CommandProcessor;
import com.intellij.openapi.extensions.ExtensionPointName;
import com.intellij.openapi.module.Module;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.Computable;
import com.intellij.openapi.util.Condition;
import com.intellij.openapi.util.TextRange;
import com.intellij.psi.PsiDocumentManager;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiElementVisitor;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiRecursiveVisitor;
import java.util.ArrayDeque;
import java.util.List;
import java.util.Objects;

public abstract class InspectionManager {
    public static final ExtensionPointName<Condition<PsiElement>> CANT_BE_STATIC_EXTENSION =
            ExtensionPointName.create("com.intellij.cantBeStatic");

    private static final class ProjectInspectionManager extends InspectionManager {
        private final Project project;
        private ProjectInspectionManager(Project project) { this.project = project; }
        @Override public Project getProject() { return project; }
    }

    private static final class ModuleDescriptor extends CommonProblemDescriptorImpl implements ModuleProblemDescriptor {
        private final Module module;
        private ModuleDescriptor(String description, Module module, QuickFix<?>[] fixes) {
            super(description, fixes);
            this.module = module;
        }
        @Override public Module getModule() { return module; }
    }

    public static InspectionManager getInstance(Project project) {
        Objects.requireNonNull(project);
        if (project.isDisposed()) throw new IllegalStateException("The inspection project is disposed");
        return project.getService(ProjectInspectionManager.class);
    }

    public abstract Project getProject();

    public CommonProblemDescriptor createProblemDescriptor(String description, QuickFix<?>... fixes) {
        return new CommonProblemDescriptorImpl(description, fixes);
    }

    public ModuleProblemDescriptor createProblemDescriptor(String description, Module module, QuickFix<?>... fixes) {
        if (module.getProject() != getProject()) throw new IllegalArgumentException("Module belongs to a different project");
        return new ModuleDescriptor(description, module, fixes);
    }

    private ProblemDescriptor descriptor(PsiElement start, PsiElement end, TextRange range, String description,
                                         ProblemHighlightType highlight, boolean afterEndOfLine, boolean showTooltip,
                                         boolean onTheFly, LocalQuickFix[] fixes) {
        if (start.getProject() != getProject()) throw new IllegalArgumentException("Problem belongs to a different project");
        return new ProblemDescriptorBase(start, end, description, LocalQuickFix.notNullElements(fixes), highlight,
                afterEndOfLine, range, showTooltip, onTheFly);
    }

    public ProblemDescriptor createProblemDescriptor(PsiElement element, String description, LocalQuickFix fix,
                                                     ProblemHighlightType type, boolean onTheFly) {
        return createProblemDescriptor(element, description, onTheFly, type, false, LocalQuickFix.notNullElements(fix));
    }

    public ProblemDescriptor createProblemDescriptor(PsiElement element, String description, boolean onTheFly,
                                                     LocalQuickFix[] fixes, ProblemHighlightType type) {
        return createProblemDescriptor(element, description, onTheFly, type, false, fixes);
    }

    public ProblemDescriptor createProblemDescriptor(PsiElement element, String description, LocalQuickFix[] fixes,
                                                     ProblemHighlightType type, boolean onTheFly, boolean showTooltip) {
        return descriptor(element, element, null, description, type, false, showTooltip, onTheFly, fixes);
    }

    public ProblemDescriptor createProblemDescriptor(PsiElement start, PsiElement end, String description,
                                                     ProblemHighlightType type, boolean onTheFly, LocalQuickFix... fixes) {
        return descriptor(start, end, null, description, type, false, true, onTheFly, fixes);
    }

    public ProblemDescriptor createProblemDescriptor(PsiElement element, TextRange range, String description,
                                                     ProblemHighlightType type, boolean onTheFly, LocalQuickFix... fixes) {
        return descriptor(element, element, range, description, type, false, true, onTheFly, fixes);
    }

    public ProblemDescriptor createProblemDescriptor(PsiElement element, String description, boolean onTheFly,
                                                     ProblemHighlightType type, boolean afterEndOfLine, LocalQuickFix... fixes) {
        return descriptor(element, element, null, description, type, afterEndOfLine, true, onTheFly, fixes);
    }

    public ProblemDescriptor createProblemDescriptor(PsiElement element, String description, LocalQuickFix fix,
                                                     ProblemHighlightType type) {
        return createProblemDescriptor(element, description, fix, type, false);
    }

    public ProblemDescriptor createProblemDescriptor(PsiElement element, String description, LocalQuickFix[] fixes,
                                                     ProblemHighlightType type) {
        return createProblemDescriptor(element, description, false, fixes, type);
    }

    public ProblemDescriptor createProblemDescriptor(PsiElement element, String description, LocalQuickFix[] fixes,
                                                     ProblemHighlightType type, boolean onTheFly) {
        return createProblemDescriptor(element, description, onTheFly, fixes, type);
    }

    public ProblemDescriptor createProblemDescriptor(PsiElement start, PsiElement end, String description,
                                                     ProblemHighlightType type, LocalQuickFix... fixes) {
        return createProblemDescriptor(start, end, description, type, false, fixes);
    }

    public List<ProblemDescriptor> defaultProcessFile(LocalInspectionTool tool, PsiFile file) {
        return inspectFile(tool, file, false);
    }

    public final List<ProblemDescriptor> inspectFile(LocalInspectionTool tool, PsiFile file, boolean onTheFly) {
        if (file.getProject() != getProject()) throw new IllegalArgumentException("Inspection belongs to a different project");
        if (!file.isValid() || getProject().isDisposed()) throw new IllegalStateException("Inspection requires a live PSI file");
        return ApplicationManager.getApplication().runReadAction((Computable<List<ProblemDescriptor>>) () -> {
            if (!tool.isAvailableForFile(file)) return List.of();
            var holder = new ProblemsHolder(this, file, onTheFly);
            var range = TextRange.from(0, file.getTextLength());
            var session = new LocalInspectionToolSession(file, range, range, null);
            var visitor = Objects.requireNonNull(tool.buildVisitor(holder, onTheFly, session));
            if (visitor instanceof PsiRecursiveVisitor) throw new IllegalArgumentException("Inspection visitors must be non-recursive");
            tool.inspectionStarted(session, onTheFly);
            Throwable failure = null;
            try {
                if (visitor != PsiElementVisitor.EMPTY_VISITOR) visitTree(file, visitor);
            } catch (RuntimeException | Error error) {
                failure = error;
                throw error;
            } finally {
                try { tool.inspectionFinished(session, holder); }
                catch (RuntimeException | Error error) {
                    if (failure == null) throw error;
                    if (failure != error) failure.addSuppressed(error);
                }
            }
            return holder.getResults().stream().filter(problem -> !tool.isSuppressedFor(problem.getPsiElement())).toList();
        });
    }

    private static void visitTree(PsiFile root, PsiElementVisitor visitor) {
        var pending = new ArrayDeque<PsiElement>();
        pending.push(root);
        while (!pending.isEmpty()) {
            ProgressManager.checkCanceled();
            var current = pending.pop();
            current.accept(visitor);
            var children = current.getChildren();
            for (int i = children.length - 1; i >= 0; i--) pending.push(children[i]);
        }
    }

    /** Applies a registered local fix to its current PSI under the owning command. */
    public final void applyFix(ProblemDescriptor descriptor, LocalQuickFix fix) {
        Objects.requireNonNull(fix);
        var element = descriptor.getPsiElement();
        if (element == null || !element.isValid() || element.getProject() != getProject() || getProject().isDisposed())
            throw new IllegalStateException("The inspection result no longer belongs to a live project element");
        var registered = descriptor.getFixes();
        if (registered == null || java.util.Arrays.stream(registered).noneMatch(candidate -> candidate == fix))
            throw new IllegalArgumentException("The quick fix is not registered for this problem");
        var file = ProblemDescriptorBase.anchorFile(element);
        var document = file == null ? null : PsiDocumentManager.getInstance(getProject()).getDocument(file);
        var app = ApplicationManager.getApplication();
        Runnable operation = () -> {
            var current = descriptor.getPsiElement();
            if (current == null || !current.isValid() || getProject().isDisposed())
                throw new IllegalStateException("The inspection result is stale");
            if (document != null && !file.textMatches(document.getCharsSequence()))
                throw new IllegalStateException("The inspection result does not match the current document");
            fix.applyFix(getProject(), descriptor);
        };
        var write = fix.startInWriteAction();
        CommandProcessor.getInstance().executeCommand(getProject(), () -> {
            if (write) app.runWriteAction(operation);
            else operation.run();
        }, fix.getName(), null, document);
    }
}
