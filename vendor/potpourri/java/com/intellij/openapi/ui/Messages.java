package com.intellij.openapi.ui;

import com.intellij.openapi.project.Project;
import javax.swing.*;
import potpourri.Bridge;
import potpourri.WindowPool;

public final class Messages {
    public static final int YES = 0;
    public static final int NO = 1;

    public static Icon getWarningIcon() { return UIManager.getIcon("OptionPane.warningIcon"); }

    public static int showYesNoDialog(Project project, String message, String title, Icon icon) {
        if (!Bridge.canConfirmSynchronously())
            return WindowPool.confirmInWindow(title, message) ? YES : NO;
        var dialog = new DialogWrapper(project) {
            @Override protected JComponent createCenterPanel() {
                return new JLabel(message, icon, SwingConstants.LEADING);
            }
        };
        dialog.setTitle(title);
        dialog.setOKButtonText("Yes");
        dialog.setCancelButtonText("No");
        dialog.init();
        return dialog.showAndGet() ? YES : NO;
    }

    public static javax.swing.Icon getQuestionIcon() { return javax.swing.UIManager.getIcon("OptionPane.questionIcon"); }
    public static void showInfoMessage(String message, String title) { Bridge.info(title, message); }
    public static void showInfoMessage(Project project, String message, String title) { Bridge.info(title, message); }
}
