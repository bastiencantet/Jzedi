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
        return confirm(project, message, title, icon, "Yes", "No") ? YES : NO;
    }

    static boolean confirm(Project project, String message, String title, Icon icon,
                           String acceptText, String cancelText) {
        if (!Bridge.canConfirmSynchronously())
            return WindowPool.confirmInWindow(title, message, acceptText, cancelText);
        var dialog = new DialogWrapper(project) {
            @Override protected JComponent createCenterPanel() {
                return new JLabel(message, icon, SwingConstants.LEADING);
            }
        };
        dialog.setTitle(title);
        dialog.setOKButtonText(acceptText);
        dialog.setCancelButtonText(cancelText);
        dialog.init();
        return dialog.showAndGet();
    }

    public static javax.swing.Icon getQuestionIcon() { return javax.swing.UIManager.getIcon("OptionPane.questionIcon"); }
    public static void showInfoMessage(String message, String title) { Bridge.info(title, message); }
    public static void showInfoMessage(Project project, String message, String title) { Bridge.info(title, message); }
}
