package com.intellij.codeInspection;

import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.TextRange;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiReference;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

public class ProblemsHolder {
    private final InspectionManager manager;
    private final PsiFile file;
    private final boolean onTheFly;
    private final List<ProblemDescriptor> problems = new ArrayList<>();

    public ProblemsHolder(InspectionManager manager, PsiFile file, boolean onTheFly) {
        this.manager = Objects.requireNonNull(manager);
        this.file = Objects.requireNonNull(file);
        if (manager.getProject() != file.getProject()) throw new IllegalArgumentException("Inspection belongs to a different project");
        this.onTheFly = onTheFly;
    }

    public void registerProblem(PsiElement element, String description, LocalQuickFix... fixes) {
        registerProblem(element, description, ProblemHighlightType.GENERIC_ERROR_OR_WARNING, fixes);
    }

    public void registerProblem(PsiElement element, String description, ProblemHighlightType highlight, LocalQuickFix... fixes) {
        registerProblem(element, description, highlight, null, fixes);
    }

    public void registerProblem(ProblemDescriptor descriptor) {
        var element = Objects.requireNonNull(descriptor).getPsiElement();
        if (element != null && !isInPsiFile(element)) throw new IllegalArgumentException("Problem belongs to a different file");
        saveProblem(descriptor);
    }

    protected void saveProblem(ProblemDescriptor descriptor) { problems.add(descriptor); }
    protected boolean isInPsiFile(PsiElement element) { return ProblemDescriptorBase.anchorFile(element) == file; }

    protected void redirectProblem(ProblemDescriptor descriptor, PsiElement target) {
        registerProblem(target, descriptor.getDescriptionTemplate(), descriptor.getHighlightType());
    }

    public void registerProblem(PsiReference reference, String description, ProblemHighlightType highlight) {
        var fixes = reference instanceof LocalQuickFixProvider provider ? provider.getQuickFixes() : LocalQuickFix.EMPTY_ARRAY;
        registerProblemForReference(reference, highlight, description, fixes);
    }

    public void registerProblemForReference(PsiReference reference, ProblemHighlightType highlight,
                                            String description, LocalQuickFix... fixes) {
        var element = reference.getElement();
        registerProblem(element, description, highlight, reference.getRangeInElement(), fixes);
    }

    public void registerProblem(PsiReference reference) { registerProblem(reference, ProblemHighlightType.LIKE_UNKNOWN_SYMBOL); }
    public void registerProblem(PsiReference reference, ProblemHighlightType highlight) {
        registerProblem(reference, unresolvedReferenceMessage(reference), highlight);
    }

    public static String unresolvedReferenceMessage(PsiReference reference) {
        return "Cannot resolve symbol '" + reference.getRangeInElement().substring(reference.getElement().getText()) + "'";
    }

    public void registerPossibleProblem(PsiElement element) {
        registerProblem(element, "possible problem", ProblemHighlightType.POSSIBLE_PROBLEM);
    }

    public void registerProblem(PsiElement element, TextRange range, String description, LocalQuickFix... fixes) {
        registerProblem(element, description, ProblemHighlightType.GENERIC_ERROR_OR_WARNING, range, fixes);
    }

    public void registerProblem(PsiElement element, String description, ProblemHighlightType highlight,
                                TextRange range, LocalQuickFix... fixes) {
        registerProblem(manager.createProblemDescriptor(element, range, description, highlight, onTheFly, fixes));
    }

    public void clearResults() { problems.clear(); }
    public List<ProblemDescriptor> getResults() { return problems; }
    public ProblemDescriptor[] getResultsArray() { return getResults().toArray(ProblemDescriptor.EMPTY_ARRAY); }
    public final InspectionManager getManager() { return manager; }
    public boolean hasResults() { return !problems.isEmpty(); }
    public int getResultCount() { return problems.size(); }
    public boolean isOnTheFly() { return onTheFly; }
    public PsiFile getFile() { return file; }
    public final Project getProject() { return manager.getProject(); }

    public ProblemBuilder problem(PsiElement element, String description) { return new ProblemBuilder(element, description); }

    public final class ProblemBuilder {
        private final PsiElement element;
        private final String description;
        private final List<LocalQuickFix> fixes = new ArrayList<>();
        private ProblemHighlightType highlight = ProblemHighlightType.GENERIC_ERROR_OR_WARNING;
        private TextRange range;

        private ProblemBuilder(PsiElement element, String description) {
            this.element = Objects.requireNonNull(element);
            this.description = Objects.requireNonNull(description);
        }

        public ProblemBuilder highlight(ProblemHighlightType type) { highlight = Objects.requireNonNull(type); return this; }
        public ProblemBuilder range(TextRange withinElement) { range = Objects.requireNonNull(withinElement); return this; }
        public ProblemBuilder fix(LocalQuickFix fix) { fixes.add(Objects.requireNonNull(fix)); return this; }
        public ProblemBuilder maybeFix(LocalQuickFix fix) { return fix == null ? this : fix(fix); }
        public void register() {
            registerProblem(element, description, highlight, range, fixes.toArray(LocalQuickFix.EMPTY_ARRAY));
        }
    }
}
