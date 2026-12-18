package com.intellij.openapi.ui;

import com.intellij.ide.DataManager;
import com.intellij.openapi.actionSystem.CommonDataKeys;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.project.Project;
import java.awt.Component;
import java.util.Objects;
import javax.swing.*;
import potpourri.Bridge;
import potpourri.WindowPool;

public class Messages {
    public static final int OK = 0;
    public static final int YES = 0;
    public static final int NO = 1;
    public static final int CANCEL = 2;
    public static final String OK_BUTTON = "OK";
    public static final String CANCEL_BUTTON = "Cancel";

    public static String getOkButton() { return OK_BUTTON; }
    public static String getCancelButton() { return CANCEL_BUTTON; }
    public static String getYesButton() { return "Yes"; }
    public static String getNoButton() { return "No"; }

    public static Icon getErrorIcon() { return UIManager.getIcon("OptionPane.errorIcon"); }
    public static Icon getInformationIcon() { return UIManager.getIcon("OptionPane.informationIcon"); }

    public static Icon getWarningIcon() { return UIManager.getIcon("OptionPane.warningIcon"); }

    public static int showYesNoDialog(Project project, String message, String title, Icon icon) {
        return showYesNoDialog(project, message, title, getYesButton(), getNoButton(), icon);
    }

    public static int showYesNoDialog(Project project, String message, String title,
                                      String yesText, String noText, Icon icon) {
        return confirm(project, message, title, icon, yesText, noText) ? YES : NO;
    }

    public static int showYesNoDialog(String message, String title, Icon icon) {
        return showYesNoDialog((Project) null, message, title, icon);
    }

    public static int showYesNoDialog(String message, String title, String yesText, String noText, Icon icon) {
        return showYesNoDialog(null, message, title, yesText, noText, icon);
    }

    public static int showYesNoDialog(Component parent, String message, String title, Icon icon) {
        return showYesNoDialog(projectFor(parent), message, title, icon);
    }

    public static int showOkCancelDialog(Project project, String message, String title, Icon icon) {
        return showOkCancelDialog(project, message, title, getOkButton(), getCancelButton(), icon);
    }

    public static int showOkCancelDialog(Project project, String message, String title,
                                         String okText, String cancelText, Icon icon) {
        return confirm(project, message, title, icon, okText, cancelText) ? OK : CANCEL;
    }

    public static int showOkCancelDialog(String message, String title, Icon icon) {
        return showOkCancelDialog((Project) null, message, title, icon);
    }

    public static int showOkCancelDialog(String message, String title, String okText, String cancelText, Icon icon) {
        return showOkCancelDialog((Project) null, message, title, okText, cancelText, icon);
    }

    public static int showOkCancelDialog(Component parent, String message, String title, Icon icon) {
        return showOkCancelDialog(projectFor(parent), message, title, icon);
    }

    public static int showOkCancelDialog(Component parent, String message, String title,
                                         String okText, String cancelText, Icon icon) {
        return showOkCancelDialog(projectFor(parent), message, title, okText, cancelText, icon);
    }

    static boolean confirm(Project project, String message, String title, Icon icon,
                           String acceptText, String cancelText) {
        project = ownedProject(project);
        if (project != null && project.isDisposed()) return false;
        if (!Bridge.canConfirmSynchronously()) {
            if (WindowPool.callerWindowOwner() == null)
                throw new IllegalStateException("No plugin window for the confirmation");
            return Bridge.confirmMessage(project, title, message, icon, acceptText, cancelText);
        }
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

    public record InputRequest(String message, String title, Icon icon, String initialValue) {}

    @FunctionalInterface
    public interface InputHost {
        String input(InputRequest request);
    }

    private record InputScope(ClassLoader owner, InputHost host, InputScope previous) {}
    private static final ThreadLocal<InputScope> INPUT_HOST = new ThreadLocal<>();
    private static final StackWalker INPUT_CALLER = StackWalker.getInstance(StackWalker.Option.RETAIN_CLASS_REFERENCE);

    public static AutoCloseable withInputHost(ClassLoader owner, InputHost host) {
        requireEdt();
        var scope = new InputScope(Objects.requireNonNull(owner), Objects.requireNonNull(host), INPUT_HOST.get());
        INPUT_HOST.set(scope);
        return () -> {
            requireEdt();
            if (INPUT_HOST.get() != scope) throw new IllegalStateException("Input hosts must close in reverse order");
            if (scope.previous() == null) INPUT_HOST.remove();
            else INPUT_HOST.set(scope.previous());
        };
    }

    private static void requireEdt() {
        if (!SwingUtilities.isEventDispatchThread()) throw new IllegalStateException("Input hosts require the Swing event dispatch thread");
    }

    public static String showInputDialog(String message, String title, Icon icon) {
        return showInputDialog(message, title, icon, null, null);
    }

    public static String showInputDialog(String message, String title, Icon icon,
                                         String initialValue, InputValidator validator) {
        return showInputDialog((Project) null, message, title, icon, initialValue, validator);
    }

    public static String showInputDialog(Project project, String message, String title, Icon icon) {
        return showInputDialog(project, message, title, icon, null, null);
    }

    public static String showInputDialog(Component parent, String message, String title, Icon icon) {
        return showInputDialog(projectFor(parent), message, title, icon);
    }

    public static String showInputDialog(Component parent, String message, String title, Icon icon,
                                         String initialValue, InputValidator validator) {
        return showInputDialog(projectFor(parent), message, title, icon, initialValue, validator);
    }

    public static String showInputDialog(Project project, String message, String title, Icon icon,
                                         String initialValue, InputValidator validator) {
        project = ownedProject(project);
        if (project != null && project.isDisposed()) return null;
        var scope = INPUT_HOST.get();
        if (scope != null && INPUT_CALLER.walk(frames -> frames
                .dropWhile(frame -> frame.getDeclaringClass() == Messages.class)
                .findFirst().orElseThrow().getDeclaringClass().getClassLoader()) == scope.owner()) {
            String input = scope.host().input(new InputRequest(message, title, icon, initialValue));
            return input != null && (validator == null || validator.checkInput(input) && validator.canClose(input))
                    ? input : null;
        }
        if (!Bridge.canConfirmSynchronously())
            return WindowPool.inputInWindow(project, title, message, initialValue, validator);
        var field = new JTextField(initialValue);
        var dialog = new DialogWrapper(project) {
            @Override protected JComponent createCenterPanel() {
                var panel = new JPanel(new java.awt.BorderLayout());
                var label = new JLabel(message, icon, SwingConstants.LEADING);
                label.setLabelFor(field);
                panel.add(label, java.awt.BorderLayout.NORTH);
                panel.add(field, java.awt.BorderLayout.CENTER);
                return panel;
            }

            @Override public boolean isOKActionEnabled() {
                return validator == null || validator.checkInput(field.getText());
            }

            @Override protected void doOKAction() {
                if (isOKActionEnabled() && (validator == null || validator.canClose(field.getText())))
                    super.doOKAction();
            }
        };
        dialog.setTitle(title);
        dialog.init();
        return dialog.showAndGet() ? field.getText() : null;
    }

    private static Project projectFor(Component component) {
        return DataManager.getInstance().getDataContext(component).getData(CommonDataKeys.PROJECT);
    }

    private static Project ownedProject(Project requested) {
        var current = WindowPool.currentWindowProject();
        if (requested != null && !requested.isDisposed() && current != null && requested != current)
            throw new IllegalArgumentException("Dialog belongs to a different project");
        return requested == null ? current : requested;
    }

    public static void showMessageDialog(Project project, String message, String title, Icon icon) {
        var owner = ownedProject(project);
        if (owner != null && owner.isDisposed()) return;
        var app = ApplicationManager.getApplication();
        app.invokeAndWait(() -> {
            if (owner != null && owner.isDisposed()) return;
            var dialog = new DialogWrapper(owner) {
                @Override protected JComponent createCenterPanel() {
                    return new JLabel(message, icon, SwingConstants.LEADING);
                }

                @Override public boolean bridgeShowCancelButton() { return false; }
            };
            dialog.setTitle(title);
            dialog.init();
            dialog.show();
        });
    }

    public static void showMessageDialog(Component parent, String message, String title, Icon icon) {
        showMessageDialog(projectFor(parent), message, title, icon);
    }

    public static void showMessageDialog(String message, String title, Icon icon) {
        showMessageDialog((Project) null, message, title, icon);
    }

    public static void showErrorDialog(Project project, String message, String title) {
        showMessageDialog(project, message, title, getErrorIcon());
    }

    public static void showErrorDialog(Component parent, String message, String title) {
        showErrorDialog(projectFor(parent), message, title);
    }

    public static void showErrorDialog(Component parent, String message) { showErrorDialog(parent, message, "Error"); }
    public static void showErrorDialog(String message, String title) { showErrorDialog((Project) null, message, title); }

    public static void showWarningDialog(Project project, String message, String title) {
        showMessageDialog(project, message, title, getWarningIcon());
    }

    public static void showWarningDialog(Component parent, String message, String title) {
        showWarningDialog(projectFor(parent), message, title);
    }

    public static void showWarningDialog(String message, String title) { showWarningDialog((Project) null, message, title); }

    public static void showInfoMessage(Component parent, String message, String title) {
        showMessageDialog(parent, message, title, getInformationIcon());
    }

    public static javax.swing.Icon getQuestionIcon() { return javax.swing.UIManager.getIcon("OptionPane.questionIcon"); }
    public static void showInfoMessage(String message, String title) { Bridge.info(title, message); }
    public static void showInfoMessage(Project project, String message, String title) { Bridge.info(title, message); }
}
