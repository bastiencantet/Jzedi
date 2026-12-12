package com.intellij.psi;

import com.intellij.openapi.vfs.VirtualFile;
import javax.swing.Icon;

public interface PsiFileSystemItem extends PsiNamedElement {
    VirtualFile getVirtualFile();

    default Icon getIcon(int flags) {
        Icon provided = com.intellij.ide.IconProvider.findIcon(this, flags);
        if (provided != null) return provided;
        var file = getVirtualFile();
        return file == null ? null : file.getFileType().getIcon();
    }
}
