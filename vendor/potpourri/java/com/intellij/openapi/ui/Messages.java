package com.intellij.openapi.ui;

import com.intellij.openapi.project.Project;
import java.util.Objects;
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
        var scope = INPUT_HOST.get();
        if (scope != null && INPUT_CALLER.walk(frames -> frames
                .dropWhile(frame -> frame.getDeclaringClass() == Messages.class)
                .findFirst().orElseThrow().getDeclaringClass().getClassLoader()) == scope.owner()) {
            String input = scope.host().input(new InputRequest(message, title, icon, initialValue));
            return input != null && (validator == null || validator.checkInput(input) && validator.canClose(input))
                    ? input : null;
        }
        if (!Bridge.canConfirmSynchronously())
            return WindowPool.inputInWindow(title, message, initialValue, validator);
        var field = new JTextField(initialValue);
        var dialog = new DialogWrapper(false) {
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

    public static javax.swing.Icon getQuestionIcon() { return javax.swing.UIManager.getIcon("OptionPane.questionIcon"); }
    public static void showInfoMessage(String message, String title) { Bridge.info(title, message); }
    public static void showInfoMessage(Project project, String message, String title) { Bridge.info(title, message); }
}
