package com.intellij.ide.util.treeView.smartTree;

import java.util.Comparator;

public interface Sorter extends TreeAction {
    Sorter[] EMPTY_ARRAY = new Sorter[0];
    Sorter ALPHA_SORTER = new Sorter() {
        private final Comparator<TreeElement> byName = Comparator.comparing(Sorter::name, String.CASE_INSENSITIVE_ORDER);
        @Override public Comparator<TreeElement> getComparator() { return byName; }
        @Override public boolean isVisible() { return true; }
        @Override public String getName() { return getAlphaSorterId(); }
        @Override public ActionPresentation getPresentation() {
            return new ActionPresentationData("Sort Alphabetically", "Sort elements by their displayed name", null);
        }
    };

    static String getAlphaSorterId() { return "ALPHA_SORTER"; }

    @SuppressWarnings("rawtypes")
    Comparator getComparator();
    boolean isVisible();

    private static String name(TreeElement element) {
        var presentation = element.getPresentation();
        var text = presentation == null ? null : presentation.getPresentableText();
        return text == null ? "" : text;
    }
}
