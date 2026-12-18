package com.intellij.psi.impl;

import com.intellij.ide.IconProvider;
import com.intellij.openapi.util.Iconable;
import com.intellij.openapi.util.UserDataHolderBase;
import com.intellij.psi.PsiElement;
import com.intellij.ui.icons.RowIcon;
import javax.swing.Icon;

public abstract class ElementBase extends UserDataHolderBase implements Iconable {
    public static final int FLAGS_LOCKED = 2048;

    @Override public Icon getIcon(int flags) {
        if (this instanceof PsiElement element) {
            if (!element.isValid()) return null;
            var provided = IconProvider.findIcon(element, flags);
            if (provided != null) return provided;
        }
        return getElementIcon(flags);
    }

    protected Icon getElementIcon(int flags) { return getAdjustedBaseIcon(computeBaseIcon(flags), flags); }
    protected Icon computeBaseIcon(int flags) { return getBaseIcon(); }
    protected Icon getBaseIcon() {
        if (this instanceof PsiElement element) {
            var file = element.getContainingFile();
            if (file != null && file.getFileType() != null) return file.getFileType().getIcon();
        }
        return null;
    }
    protected Icon getAdjustedBaseIcon(Icon icon, int flags) { return icon; }
    protected boolean isVisibilitySupported() { return false; }

    public static RowIcon buildRowIcon(Icon base, Icon visibility) {
        return new com.intellij.ui.RowIcon(base, visibility);
    }
    public static Icon iconWithVisibilityIfNeeded(int flags, Icon base, Icon visibility) {
        return (flags & ICON_FLAG_VISIBILITY) != 0 ? buildRowIcon(base, visibility) : base;
    }

    public static int transformFlags(PsiElement element, int flags) {
        int result = flags & ~ICON_FLAG_READ_STATUS;
        if ((flags & ICON_FLAG_READ_STATUS) != 0 && !element.isWritable()) result |= FLAGS_LOCKED;
        return result;
    }
}
