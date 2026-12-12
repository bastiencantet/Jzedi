package com.intellij.ide;

import com.intellij.openapi.extensions.ExtensionPointName;
import com.intellij.openapi.project.DumbService;
import com.intellij.openapi.project.PossiblyDumbAware;
import com.intellij.psi.PsiElement;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;
import javax.swing.Icon;

public abstract class IconProvider implements PossiblyDumbAware {
    public static final ExtensionPointName<IconProvider> EXTENSION_POINT_NAME =
            new ExtensionPointName<>("com.intellij.iconProvider");

    private static final ThreadLocal<Set<PsiElement>> ACTIVE =
            ThreadLocal.withInitial(() -> Collections.newSetFromMap(new IdentityHashMap<>()));

    public abstract Icon getIcon(PsiElement element, int flags);

    public static Icon findIcon(PsiElement element, int flags) {
        if (!element.isValid()) return null;
        var project = element.getProject();
        if (project == null || project.isDisposed()) return null;
        var active = ACTIVE.get();
        if (!active.add(element)) return null;
        try {
            boolean dumb = DumbService.isDumb(project);
            for (var candidate : EXTENSION_POINT_NAME.getExtensionList()) {
                if (dumb && !candidate.isDumbAware()) continue;
                Icon icon = candidate.getIcon(element, flags);
                if (icon != null) return icon;
            }
            return null;
        } finally {
            active.remove(element);
            if (active.isEmpty()) ACTIVE.remove();
        }
    }
}
