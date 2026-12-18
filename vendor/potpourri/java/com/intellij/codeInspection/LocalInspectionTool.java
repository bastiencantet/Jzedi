package com.intellij.codeInspection;

import com.intellij.openapi.project.PossiblyDumbAware;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiElementVisitor;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiNamedElement;
import java.util.List;
import java.util.Objects;
import java.util.regex.Pattern;

public abstract class LocalInspectionTool extends InspectionProfileEntry implements PossiblyDumbAware {
    public static final LocalInspectionTool[] EMPTY_ARRAY = new LocalInspectionTool[0];
    public static final String VALID_ID_PATTERN = "[a-zA-Z_0-9.-]+";
    private static final Pattern ID_PATTERN = Pattern.compile(VALID_ID_PATTERN);

    public static boolean isValidID(String id) { return ID_PATTERN.matcher(id).matches(); }
    public String getID() { return getShortName(); }
    @Override public final String getSuppressId() { return getID(); }
    public boolean runForWholeFile() { return false; }
    public ProblemDescriptor[] checkFile(PsiFile file, InspectionManager manager, boolean onTheFly) { return null; }
    public boolean isAvailableForFile(PsiFile file) { Objects.requireNonNull(file); return true; }

    public PsiElementVisitor buildVisitor(ProblemsHolder holder, boolean onTheFly, LocalInspectionToolSession session) {
        Objects.requireNonNull(session);
        return buildVisitor(holder, onTheFly);
    }

    public PsiElementVisitor buildVisitor(ProblemsHolder holder, boolean onTheFly) {
        Objects.requireNonNull(holder);
        return new PsiElementVisitor() {
            @Override public void visitFile(PsiFile file) {
                super.visitFile(file);
                var problems = checkFile(file, holder.getManager(), onTheFly);
                if (problems != null) for (var problem : problems) holder.registerProblem(problem);
            }
        };
    }

    public PsiNamedElement getProblemElement(PsiElement element) { return ProblemDescriptorBase.anchorFile(element); }
    public void inspectionStarted(LocalInspectionToolSession session, boolean onTheFly) {}
    public void inspectionFinished(LocalInspectionToolSession session, ProblemsHolder holder) {}

    public List<ProblemDescriptor> processFile(PsiFile file, InspectionManager manager) {
        return manager.defaultProcessFile(this, file);
    }
}
