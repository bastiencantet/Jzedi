package com.intellij.codeHighlighting;

import com.intellij.lang.annotation.HighlightSeverity;
import com.intellij.openapi.editor.colors.TextAttributesKey;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import javax.swing.Icon;

public class HighlightDisplayLevel {
    private static final ConcurrentHashMap<String, HighlightDisplayLevel> LEVELS = new ConcurrentHashMap<>();
    public static final HighlightDisplayLevel GENERIC_SERVER_ERROR_OR_WARNING = standard(HighlightSeverity.GENERIC_SERVER_ERROR_OR_WARNING);
    public static final HighlightDisplayLevel ERROR = standard(HighlightSeverity.ERROR);
    public static final HighlightDisplayLevel WARNING = standard(HighlightSeverity.WARNING);
    public static final HighlightDisplayLevel DO_NOT_SHOW = standard(HighlightSeverity.INFORMATION);
    public static final HighlightDisplayLevel CONSIDERATION_ATTRIBUTES = standard(HighlightSeverity.TEXT_ATTRIBUTES);
    public static final HighlightDisplayLevel INFO = standard(HighlightSeverity.INFO);
    public static final HighlightDisplayLevel WEAK_WARNING = standard(HighlightSeverity.WEAK_WARNING);
    public static final HighlightDisplayLevel NON_SWITCHABLE_ERROR = new HighlightDisplayLevel(HighlightSeverity.ERROR, null, true);
    public static final HighlightDisplayLevel NON_SWITCHABLE_WARNING = new HighlightDisplayLevel(HighlightSeverity.WARNING, null, true);

    private final HighlightSeverity severity;
    private final Icon icon;
    private final boolean nonSwitchable;

    private HighlightDisplayLevel(HighlightSeverity severity, Icon icon, boolean nonSwitchable) {
        this.severity = Objects.requireNonNull(severity);
        this.icon = icon;
        this.nonSwitchable = nonSwitchable;
    }

    public HighlightDisplayLevel(HighlightSeverity severity) { this(severity, null); }
    public HighlightDisplayLevel(HighlightSeverity severity, Icon icon) { this(severity, icon, false); }
    public final HighlightSeverity getSeverity() { return severity; }
    public final Icon getIcon() { return icon; }
    public final Icon getOutlineIcon() { return icon; }
    public final String getName() { return severity.getName(); }
    public boolean isNonSwitchable() { return nonSwitchable; }
    @Override public String toString() { return getName(); }

    private static HighlightDisplayLevel standard(HighlightSeverity severity) {
        return LEVELS.computeIfAbsent(severity.getName(), ignored -> new HighlightDisplayLevel(severity));
    }

    public static final HighlightDisplayLevel find(String name) { return LEVELS.get(name); }
    public static final HighlightDisplayLevel find(HighlightSeverity severity) { return find(severity.getName()); }
    public static final void registerSeverity(HighlightSeverity severity, TextAttributesKey attributes, Icon icon) {
        LEVELS.put(severity.getName(), new HighlightDisplayLevel(severity, icon));
    }
}
