package com.intellij.execution.process;

public final class LocalPtyOptions {
    public static final Companion Companion = new Companion();
    public static final LocalPtyOptions DEFAULT = Companion.defaults();

    private final boolean consoleMode;
    private final boolean useCygwinLaunch;
    private final int initialColumns;
    private final int initialRows;

    private LocalPtyOptions(Builder builder) {
        consoleMode = builder.consoleMode;
        useCygwinLaunch = builder.useCygwinLaunch;
        initialColumns = builder.initialColumns;
        initialRows = builder.initialRows;
    }

    public boolean getConsoleMode() { return consoleMode; }
    public boolean getUseCygwinLaunch() { return useCygwinLaunch; }
    public int getInitialColumns() { return initialColumns; }
    public int getInitialRows() { return initialRows; }
    public boolean getUseWinConPty() { return Companion.shouldUseWinConPty(); }

    public Builder builder() {
        return new Builder().consoleMode(consoleMode).useCygwinLaunch(useCygwinLaunch)
            .initialColumns(initialColumns).initialRows(initialRows);
    }

    public static final class Companion {
        public LocalPtyOptions defaults() { return new Builder().build(); }
        public boolean shouldUseWinConPty() {
            return com.intellij.openapi.util.SystemInfo.isWindows
                && com.intellij.openapi.util.registry.Registry.is("terminal.use.conpty.on.windows", true);
        }
    }

    public static final class Builder {
        private boolean consoleMode;
        private boolean useCygwinLaunch;
        private int initialColumns = -1;
        private int initialRows = -1;

        public Builder consoleMode(boolean value) { consoleMode = value; return this; }
        public Builder useCygwinLaunch(boolean value) { useCygwinLaunch = value; return this; }
        public Builder initialColumns(int value) { initialColumns = value; return this; }
        public Builder initialRows(int value) { initialRows = value; return this; }
        public LocalPtyOptions build() { return new LocalPtyOptions(this); }
    }
}
