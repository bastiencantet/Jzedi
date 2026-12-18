package com.intellij.codeInspection;

import com.intellij.openapi.diagnostic.Logger;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.Segment;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import com.intellij.psi.SmartPsiElementPointer;
import java.util.Objects;

public abstract class LocalQuickFixOnPsiElement implements LocalQuickFix, Cloneable {
    protected static final Logger LOG = Logger.getInstance(LocalQuickFixOnPsiElement.class);
    protected final SmartPsiElementPointer<PsiElement> myStartElement;
    protected final SmartPsiElementPointer<PsiElement> myEndElement;

    protected LocalQuickFixOnPsiElement(PsiElement element) { this(element, element); }

    public LocalQuickFixOnPsiElement(PsiElement start, PsiElement end) {
        if (start != null && end != null && (start.getProject() != end.getProject()
                || ProblemDescriptorBase.anchorFile(start) != ProblemDescriptorBase.anchorFile(end))) {
            throw new IllegalArgumentException("Quick fix endpoints belong to different files");
        }
        myStartElement = start == null ? null : new ElementPointer(start);
        myEndElement = end == null || end == start ? myStartElement : new ElementPointer(end);
    }

    private record ElementPointer(PsiElement element) implements SmartPsiElementPointer<PsiElement> {
        @Override public PsiElement getElement() {
            var project = getProject();
            return element.isValid() && (project == null || !project.isDisposed()) ? element : null;
        }
        @Override public Project getProject() { return element.getProject(); }
        @Override public PsiFile getContainingFile() { return getElement() == null ? null : ProblemDescriptorBase.anchorFile(element); }
        @Override public VirtualFile getVirtualFile() {
            var file = getContainingFile();
            return file == null ? null : file.getVirtualFile();
        }
        @Override public Segment getRange() { return getElement() == null ? null : element.getTextRange(); }
        @Override public Segment getPsiRange() { return getRange(); }
    }

    @Override public final String getName() { return getText(); }
    public abstract String getText();
    public PsiElement getStartElement() { return myStartElement == null ? null : myStartElement.getElement(); }
    public PsiElement getEndElement() { return myEndElement == null ? null : myEndElement.getElement(); }
    protected boolean isAvailable() {
        var start = getStartElement();
        var end = getEndElement();
        var file = start == null ? null : ProblemDescriptorBase.anchorFile(start);
        return file != null && end != null && isAvailable(start.getProject(), file, start, end);
    }

    public boolean isAvailable(Project project, PsiFile file, PsiElement start, PsiElement end) { return true; }
    public abstract void invoke(Project project, PsiFile file, PsiElement start, PsiElement end);

    @Override public final void applyFix(Project project, ProblemDescriptor descriptor) {
        var start = getStartElement();
        var end = getEndElement();
        var file = start == null ? null : ProblemDescriptorBase.anchorFile(start);
        if (start == null || end == null || file == null) throw new IllegalStateException("The quick fix PSI is stale");
        if (start.getProject() != project) throw new IllegalArgumentException("Quick fix belongs to a different project");
        if (isAvailable(project, file, start, end)) invoke(project, file, start, end);
    }

    public void applyFix() {
        var start = getStartElement();
        if (start == null) throw new IllegalStateException("The quick fix PSI is stale");
        var project = Objects.requireNonNull(start.getProject());
        var manager = InspectionManager.getInstance(project);
        var problem = manager.createProblemDescriptor(start, getText(), this, ProblemHighlightType.INFORMATION);
        manager.applyFix(problem, this);
    }

    @Override public PsiElement getElementToMakeWritable(PsiFile file) {
        var start = getStartElement();
        return startInWriteAction() && start != null && ProblemDescriptorBase.anchorFile(start) == file ? start : null;
    }
}
