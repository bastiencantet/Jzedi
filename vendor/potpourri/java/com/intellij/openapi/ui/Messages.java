package com.intellij.openapi.ui;

import com.intellij.openapi.project.Project;
import potpourri.Bridge;

public final class Messages {
    public static javax.swing.Icon getQuestionIcon() { return javax.swing.UIManager.getIcon("OptionPane.questionIcon"); }
    public static void showInfoMessage(String message, String title) { Bridge.info(title, message); }
    public static void showInfoMessage(Project project, String message, String title) { Bridge.info(title, message); }
}
