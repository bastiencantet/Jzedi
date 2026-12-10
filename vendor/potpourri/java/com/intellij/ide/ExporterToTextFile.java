package com.intellij.ide;

import java.util.TooManyListenersException;
import javax.swing.JComponent;
import javax.swing.event.ChangeListener;

public interface ExporterToTextFile {
    default JComponent getSettingsEditor() { return null; }
    default void addSettingsChangedListener(ChangeListener listener) throws TooManyListenersException {}
    default void removeSettingsChangedListener(ChangeListener listener) {}
    String getReportText();
    String getDefaultFilePath();
    default void exportedTo(String filePath) {}
    boolean canExport();
}
