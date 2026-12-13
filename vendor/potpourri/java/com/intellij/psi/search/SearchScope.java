package com.intellij.psi.search;

import com.intellij.openapi.vfs.VirtualFile;
import javax.swing.Icon;

public abstract class SearchScope {
    protected int calcHashCode() { return System.identityHashCode(this); }
    @Override public int hashCode() { return calcHashCode(); }
    public String getDisplayName() { return "Unknown scope"; }
    public Icon getIcon() { return null; }
    public abstract SearchScope intersectWith(SearchScope other);
    public abstract SearchScope union(SearchScope other);
    public abstract boolean contains(VirtualFile file);
}
