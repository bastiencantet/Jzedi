package com.intellij.psi;

public abstract class PsiTreeAnyChangeAbstractAdapter extends PsiTreeChangeAdapter {
    protected abstract void onChange(PsiFile file);

    private void changed(PsiTreeChangeEvent event) {
        if (event == null) throw new IllegalArgumentException("Expected a PSI tree change event");
        onChange(event.getFile());
    }

    @Override public void childAdded(PsiTreeChangeEvent event) { changed(event); }
    @Override public void childRemoved(PsiTreeChangeEvent event) { changed(event); }
    @Override public void childReplaced(PsiTreeChangeEvent event) { changed(event); }
    @Override public void childMoved(PsiTreeChangeEvent event) { changed(event); }
    @Override public void childrenChanged(PsiTreeChangeEvent event) { changed(event); }
    @Override public void propertyChanged(PsiTreeChangeEvent event) { changed(event); }
}
