package potpourri;

import com.intellij.openapi.ui.InputValidator;
import com.intellij.notification.Notification;
import com.intellij.openapi.actionSystem.ActionGroup;
import com.intellij.openapi.actionSystem.ActionManager;
import com.intellij.openapi.actionSystem.ActionPlaces;
import com.intellij.openapi.actionSystem.ActionToolbar;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.DefaultActionGroup;
import com.intellij.openapi.actionSystem.DataProvider;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.progress.ProgressIndicator;
import com.intellij.openapi.progress.TaskInfo;
import com.intellij.openapi.options.ShowSettingsUtil;
import com.intellij.openapi.options.ConfigurationException;
import com.intellij.openapi.ui.DialogPanel;
import com.intellij.openapi.ui.DialogWrapper;
import com.intellij.openapi.wm.*;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Supplier;
import com.intellij.ui.components.JBList;
import com.intellij.ui.content.*;
import com.intellij.ui.content.impl.ContentManagerImpl;
import com.intellij.util.ui.StatusText;
import java.awt.AWTEvent;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Container;
import java.awt.EventQueue;
import java.awt.GraphicsEnvironment;
import java.awt.GridLayout;
import java.awt.SecondaryLoop;
import java.awt.Toolkit;
import java.beans.PropertyChangeEvent;
import java.beans.PropertyChangeListener;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.List;
import javax.swing.*;
import javax.swing.event.HyperlinkEvent;
import javax.swing.event.TableModelEvent;
import javax.swing.event.TableModelListener;
import javax.swing.table.TableModel;
import javax.swing.text.BadLocationException;
import javax.swing.text.MutableAttributeSet;
import javax.swing.text.JTextComponent;
import javax.swing.text.html.HTML;
import javax.swing.text.html.HTMLDocument;
import javax.swing.text.html.HTMLEditorKit;
import javax.swing.text.html.parser.ParserDelegator;

public final class WindowHost implements com.intellij.openapi.wm.ex.ToolWindowEx {
    String[] services = {}, servers = {};
    volatile ServicesWindow serviceView;
    com.intellij.openapi.fileEditor.ex.FileEditorManagerEx fileEditors;
    Supplier<String> backgroundError = () -> null;
    Consumer<Throwable> reportBackgroundError = ignored -> {};
    Runnable beforeSnapshot = () -> {};
    java.util.function.BooleanSupplier invalidateControls = () -> false;
    Runnable beforeRender = () -> {};
    Runnable requestUpdate = () -> {};
    BooleanSupplier hasPendingUpdates = () -> false;
    final com.intellij.util.ui.UiScopeKt.Projection uiProjection = new com.intellij.util.ui.UiScopeKt.Projection();
    private boolean projected = true;
    private boolean projectionInputCurrent = true;

    private String externalUrl;
    private final boolean clipboardText = Boolean.getBoolean("potpourri.window.clipboardText");
    private boolean clipboardDispatch;
    private WindowClipboardCapture clipboardCapture;

    public static WindowClipboardCapture beginClipboardAction(Project project, BooleanSupplier selection) {
        var host = activeDialogHost();
        if (host == null || !host.clipboardText || !host.clipboardDispatch
                || !host.projected || !host.visible || host.isDisposed()
                || host.project != project || WindowPool.currentUiProjection() != host.uiProjection
                || !selection.getAsBoolean())
            return null;
        host.clipboardDispatch = false;
        host.clipboardCapture = new WindowClipboardCapture(project, host.uiProjection, selection, host.requestUpdate);
        return host.clipboardCapture;
    }

    private void cancelClipboard() {
        if (clipboardCapture != null) clipboardCapture.cancel();
        clipboardCapture = null;
    }

    public static void requestExternalUrl(String target) {
        var host = activeDialogHost();
        if (host == null || !host.projected || host.isDisposed()
                || WindowPool.currentWindowProject() != host.project)
            throw new IllegalStateException("Opening a link requires a current tool window action");
        if (host.externalUrl != null)
            throw new IllegalStateException("Tool window action requested multiple web destinations");
        if (target == null || target.length() > 4096 || target.indexOf('\\') >= 0)
            throw new IllegalArgumentException("Invalid web destination");
        java.net.URI url;
        try {
            url = new java.net.URI(target);
        } catch (java.net.URISyntaxException invalid) {
            throw new IllegalArgumentException("Invalid web destination");
        }
        var scheme = url.getScheme();
        if (!("http".equalsIgnoreCase(scheme) || "https".equalsIgnoreCase(scheme))
                || url.getHost() == null || url.getRawUserInfo() != null || url.getPort() > 65535)
            throw new IllegalArgumentException("Invalid web destination");
        host.externalUrl = url.toASCIIString();
    }

    void setProjected(boolean projected) {
        this.projected = projected;
        if (!projected) {
            cancelSettingsChoice();
            cancelClipboard();
            projectionInputCurrent = false;
            if (confirmation != null) resolveConfirmation(confirmation, null);
            if (serviceView != null) serviceView.closeNativeMenu();
            uiProjection.hide();
        }
    }
    private record EditorProjection(com.intellij.openapi.fileEditor.ex.FileEditorManagerEx manager,
                                    com.intellij.openapi.fileEditor.FileEditor editor, JComponent tab) {}
    private EditorProjection renderingEditor;
    private java.util.Set<Component> renderedComponents;
    private final String id;
    private final Project project;
    private ToolWindowManager windowOwner;
    private final ArrayList<java.util.function.IntConsumer> controls = new ArrayList<>();
    private final java.util.Map<Integer, java.util.function.IntConsumer> afterServiceRefresh = new java.util.HashMap<>();
    private record RenderedTextField(JTextField field, String modalValue) {}
    private final java.util.Map<Integer, RenderedTextField> textFields = new java.util.HashMap<>();
    private final java.util.Map<JComponent, ChoiceWatch> choiceWatches = new java.util.IdentityHashMap<>();
    private final java.util.Map<JTable, TableWatch> tableWatches = new java.util.IdentityHashMap<>();
    private final java.util.Map<JProgressBar, ProgressBarWatch> progressBarWatches = new java.util.IdentityHashMap<>();

    private final class ProgressBarWatch implements javax.swing.event.ChangeListener, PropertyChangeListener {
        private final JProgressBar bar;
        private boolean visible;

        ProgressBarWatch(JProgressBar bar) {
            this.bar = bar;
            bar.addChangeListener(this);
            bar.addPropertyChangeListener("indeterminate", this);
            bar.addPropertyChangeListener("string", this);
            bar.addPropertyChangeListener("stringPainted", this);
            bar.addPropertyChangeListener("model", this);
        }

        @Override public void stateChanged(javax.swing.event.ChangeEvent event) { requestUpdate.run(); }
        @Override public void propertyChange(PropertyChangeEvent event) { requestUpdate.run(); }

        void close() {
            bar.removeChangeListener(this);
            bar.removePropertyChangeListener("indeterminate", this);
            bar.removePropertyChangeListener("string", this);
            bar.removePropertyChangeListener("stringPainted", this);
            bar.removePropertyChangeListener("model", this);
        }
    }


    private final class ChoiceWatch implements javax.swing.event.ListDataListener,
            javax.swing.event.ListSelectionListener, PropertyChangeListener {
        private final JComponent component;
        private ListModel<?> model;
        private final java.util.concurrent.atomic.AtomicLong revision = new java.util.concurrent.atomic.AtomicLong();
        private boolean visible;

        ChoiceWatch(JComponent component) {
            this.component = component;
            if (component instanceof JList<?> list) {
                list.addListSelectionListener(this);
                list.addPropertyChangeListener("cellRenderer", this);
            }
            if (component instanceof JBList<?>)
                component.addPropertyChangeListener(StatusText.TEXT_PROPERTY, this);
            component.addPropertyChangeListener("model", this);
            component.addPropertyChangeListener("enabled", this);
            attachModel();
        }

        private void attachModel() {
            if (model != null) model.removeListDataListener(this);
            model = component instanceof JList<?> list ? list.getModel() : ((JComboBox<?>)component).getModel();
            if (model != null) model.addListDataListener(this);
        }

        @Override public void propertyChange(PropertyChangeEvent event) {
            if ("model".equals(event.getPropertyName())) attachModel();
            if (StatusText.TEXT_PROPERTY.equals(event.getPropertyName())
                    && component instanceof JBList<?> list && !list.isEmpty()) return;
            modelChanged();
        }

        private void modelChanged() {
            revision.incrementAndGet();
            requestUpdate.run();
        }

        @Override public void intervalAdded(javax.swing.event.ListDataEvent event) { modelChanged(); }
        @Override public void intervalRemoved(javax.swing.event.ListDataEvent event) { modelChanged(); }
        @Override public void contentsChanged(javax.swing.event.ListDataEvent event) { modelChanged(); }
        @Override public void valueChanged(javax.swing.event.ListSelectionEvent event) {
            if (!event.getValueIsAdjusting()) requestUpdate.run();
        }

        void close() {
            if (component instanceof JList<?> list) {
                list.removeListSelectionListener(this);
                list.removePropertyChangeListener("cellRenderer", this);
            }
            if (component instanceof JBList<?>)
                component.removePropertyChangeListener(StatusText.TEXT_PROPERTY, this);
            component.removePropertyChangeListener("model", this);
            component.removePropertyChangeListener("enabled", this);
            if (model != null) model.removeListDataListener(this);
        }
    }

    private final class TableWatch implements TableModelListener, PropertyChangeListener {
        private final JTable table;
        private final javax.swing.event.RowSorterListener sorted = event -> changed();
        private final javax.swing.event.ListSelectionListener selected = event -> changed();
        private final java.util.concurrent.atomic.AtomicLong revision = new java.util.concurrent.atomic.AtomicLong();
        private boolean visible;

        TableWatch(JTable table) {
            this.table = table;
            table.addPropertyChangeListener("model", this);
            table.getModel().addTableModelListener(this);
            if (structuredTables) {
                table.addPropertyChangeListener("rowSorter", this);
                table.addPropertyChangeListener("selectionModel", this);
                if (table.getRowSorter() != null) table.getRowSorter().addRowSorterListener(sorted);
                table.getSelectionModel().addListSelectionListener(selected);
            }
        }

        private void changed() {
            revision.incrementAndGet();
            requestUpdate.run();
        }

        @Override public void tableChanged(TableModelEvent event) { changed(); }

        @Override public void propertyChange(PropertyChangeEvent event) {
            switch (event.getPropertyName()) {
                case "model" -> {
                    ((TableModel) event.getOldValue()).removeTableModelListener(this);
                    ((TableModel) event.getNewValue()).addTableModelListener(this);
                }
                case "rowSorter" -> {
                    if (event.getOldValue() instanceof RowSorter<?> old) old.removeRowSorterListener(sorted);
                    if (event.getNewValue() instanceof RowSorter<?> next) next.addRowSorterListener(sorted);
                }
                case "selectionModel" -> {
                    ((ListSelectionModel) event.getOldValue()).removeListSelectionListener(selected);
                    ((ListSelectionModel) event.getNewValue()).addListSelectionListener(selected);
                }
            }
            changed();
        }

        void close() {
            table.removePropertyChangeListener("model", this);
            table.getModel().removeTableModelListener(this);
            if (structuredTables) {
                table.removePropertyChangeListener("rowSorter", this);
                table.removePropertyChangeListener("selectionModel", this);
                if (table.getRowSorter() != null) table.getRowSorter().removeRowSorterListener(sorted);
                table.getSelectionModel().removeListSelectionListener(selected);
            }
        }
    }

    private static Component controlRoot(Component component) {
        while (component.getParent() != null) component = component.getParent();
        return component;
    }

    private static boolean visibleUnder(Component leaf, Component root) {
        for (Component component = leaf; component != root; component = component.getParent())
            if (component == null || !component.isVisible()) return false;
        return root.isVisible();
    }

    private void registerButton(AbstractButton button) {
        var root = controlRoot(button);
        controls.add(mode -> {
            // A plugin can remove a component or hide its parent between rendering and dispatch.
            if (!visibleUnder(button, root)) return;
            if (!button.isEnabled()) throw new IllegalStateException("Disabled control");
            if (mode == 0) {
                button.doClick(0);
                return;
            }
            String property = switch (mode) {
                case 1 -> "select";
                case 2 -> "activate";
                case 4 -> "menu";
                case 5 -> "native-menu";
                default -> throw new IllegalStateException("Unsupported service action");
            };
            Object action = button.getClientProperty(property);
            if (!(action instanceof Runnable handler)) throw new IllegalStateException("Unsupported service action");
            handler.run();
        });
    }
    private final DataOutputStream response;
    private final java.io.ByteArrayOutputStream frame = new java.io.ByteArrayOutputStream();
    private final DataOutputStream out = new DataOutputStream(frame);
    private long frameRevision;
    private ShowSettingsUtil.Session settings;
    private ShowSettingsUtil.Session renderedSettings;
    static final int SETTINGS_CHOICE_RECORD = 29;
    static final int EDITOR_TAB_IDENTITIES_RECORD = 30;
    private static final int EDITOR_TAB_IDENTITY_BYTES = Short.BYTES + Long.BYTES;
    private record EditorTabIdentity(int ordinal, long identity) {}
    private final java.util.List<EditorTabIdentity> editorTabIdentities = new java.util.ArrayList<>();
    private static final java.util.concurrent.atomic.AtomicLong SETTINGS_CHOICE_IDS =
            new java.util.concurrent.atomic.AtomicLong();
    private record SettingsChoice(long token, ShowSettingsUtil.Session session, String title,
                                  com.intellij.openapi.fileChooser.FileChooserDescriptor descriptor,
                                  com.intellij.util.Consumer<? super List<com.intellij.openapi.vfs.VirtualFile>> callback) {}
    private boolean settingsChoicesEnabled;
    private boolean settingsChoiceDispatch;
    private volatile SettingsChoice settingsChoice;
    private SettingsDictionaryFiles settingsDictionary;
    private SettingsDictionaryFiles.Selection settingsSelection;
    private boolean settingsApplying;

    private String validation;
    private boolean unsupported;
    boolean typedToggleControls;
    boolean typedToggleButtons;
    boolean structuredServiceToolbars;
    boolean structuredTables;
    static final int TASK_PROGRESS_RECORD = 32;
    private static final boolean STRUCTURED_PROGRESS =
            Boolean.getBoolean("potpourri.window.structuredProgress");
    private static final boolean SERVICE_MENU_ICONS = Boolean.getBoolean("potpourri.window.serviceMenuIcons");
    private static final int TABLE_RECORD = 23;
    private static final int TABLE_ROW_LIMIT = 64, TABLE_COLUMN_LIMIT = 16, TABLE_PAYLOAD_LIMIT = 16 * 1024;
    private static final int FRAME_RECORD_LIMIT = 512, FRAME_PAYLOAD_LIMIT = 262144;
    private static final java.util.concurrent.atomic.AtomicLong TABLE_SEQUENCE = new java.util.concurrent.atomic.AtomicLong();
    private final List<TableProjection> projectedTables = new ArrayList<>();
    private int projectedTableBytes;
    private record TableProjection(long token, byte[] payload, java.util.function.IntConsumer action) {}
    private record ProjectedRow(List<String> cells, boolean selected, Runnable select) {}

    private final boolean editorSelection = Boolean.getBoolean("potpourri.window.editorSelection");
    private final boolean editorTabIdentity = Boolean.getBoolean("potpourri.window.editorTabIdentity");
    private volatile boolean closed;
    private record ActiveTask(TaskInfo task, ProgressIndicator indicator, Runnable onClose) {}
    private final java.util.concurrent.CopyOnWriteArrayList<ActiveTask> progress = new java.util.concurrent.CopyOnWriteArrayList<>();
    private final java.util.ArrayDeque<Notification> notifications = new java.util.ArrayDeque<>();

    // The EDT runs at most one nested modal loop, even when it serves multiple loaders.
    private static WindowHost dialogHost;
    private static WindowHost modalOwner;
    private Consumer<Throwable> reply;
    private Modal modal;
    private final boolean modalDraftIdentity = Boolean.getBoolean("potpourri.window.modalDraftIdentity");
    private long nextModalFieldId;
    private Modal renderedModal;
    private record ModalProgress(SecondaryLoop loop, ProgressIndicator indicator) {}
    private ModalProgress modalProgress;
    private Confirmation confirmation;
    private Confirmation renderedConfirmation;

    private record Confirmation(String title, String message, String acceptText, String cancelText,
                                TextInput input, CompletableFuture<String> answer, SecondaryLoop loop,
                                BooleanSupplier selection) {}

    private record TextInput(JTextField field, InputValidator validator) {
        boolean isValid() { return validator == null || validator.checkInput(field.getText()); }
        boolean canAccept() { return isValid() && (validator == null || validator.canClose(field.getText())); }
    }


    static SecondaryLoop createModalLoop() {
        var queue = Toolkit.getDefaultToolkit().getSystemEventQueue();
        if (GraphicsEnvironment.isHeadless() && !(queue instanceof ModalEventQueue)) {
            var modalQueue = new ModalEventQueue();
            queue.push(modalQueue);
            queue = modalQueue;
        }
        return queue.createSecondaryLoop();
    }

    private static int actionUpdateLoops;

    static boolean enterActionUpdateLoop(SecondaryLoop loop) {
        var previousHost = dialogHost;
        var thread = Thread.currentThread();
        var previousLoader = thread.getContextClassLoader();
        dialogHost = null;
        thread.setContextClassLoader(WindowHost.class.getClassLoader());
        actionUpdateLoops++;
        try (var scope = ShowSettingsUtil.suspendWindowHost()) {
            return com.intellij.openapi.application.ServiceActionExecution.enterModalLoop(loop);
        } catch (RuntimeException | Error failure) {
            throw failure;
        } catch (Exception failure) {
            throw new IllegalStateException(failure);
        } finally {
            actionUpdateLoops--;
            thread.setContextClassLoader(previousLoader);
            dialogHost = previousHost;
        }
    }

    private static final class ModalEventQueue extends EventQueue {
        @Override protected void dispatchEvent(AWTEvent event) {
            // A projected modal has no native peer to keep the headless EDT alive.
            // AWT otherwise stops its thread as soon as the nested loop is idle.
            if ((modalOwner != null || actionUpdateLoops != 0) && event.getID() == 0
                    && event.getSource().getClass().getName().equals("sun.awt.AWTAutoShutdown")) return;
            super.dispatchEvent(event);
        }
    }

    private static final class Modal {
        final DialogWrapper dialog;
        final JComponent form;
        final SecondaryLoop loop;
        final BooleanSupplier apply;
        final BooleanSupplier selection;
        final java.util.Map<JTextField, Long> fieldIds = new java.util.IdentityHashMap<>();
        final java.util.concurrent.atomic.AtomicBoolean validationRequested = new java.util.concurrent.atomic.AtomicBoolean();
        String validation;
        boolean accepted;
        boolean done;

        Modal(DialogWrapper dialog, JComponent form, BooleanSupplier apply, BooleanSupplier selection) {
            this.dialog = dialog;
            this.form = form;
            this.apply = apply;
            this.selection = selection;
            loop = createModalLoop();
        }

        void finish(boolean answer) {
            accepted = answer;
            done = true;
            loop.exit();
        }
    }

    static void dismissPopupDialog(DialogWrapper dialog) {
        closeDialog(dialog, false);
    }

    static void closeDialog(DialogWrapper dialog, boolean accepted) {
        if (!SwingUtilities.isEventDispatchThread()) throw new IllegalStateException("Dialog closure requires the Swing event dispatch thread");
        var owner = modalOwner;
        if (owner == null) return;
        var current = owner.modal;
        if (current != null && current.dialog == dialog && !current.done) current.finish(accepted);
    }

    static WindowHost activeDialogHost() {
        return SwingUtilities.isEventDispatchThread() ? dialogHost : null;
    }

    boolean confirm(DialogWrapper dialog, JComponent form, BooleanSupplier apply) {
        if (modalOwner != null || settings != null || confirmation != null || closed)
            throw new IllegalStateException("Another form is active or this window cannot open a dialog");
        boolean asynchronous = reply == null;
        var previousHost = dialogHost;
        var selection = com.intellij.openapi.application.ServiceActionExecution.confirmationSelection(project);
        if (selection != null && !selection.getAsBoolean()) return false;
        var current = new Modal(dialog, form, apply, selection);
        cancelClipboard();
        modal = current;
        modalOwner = this;
        var panel = form instanceof DialogPanel dialogPanel ? dialogPanel : null;
        try {
            if (panel != null) panel.startValidation(() -> {
                current.validationRequested.set(true);
                requestUpdate.run();
            });
            if (!asynchronous) snapshot();
            Thread thread = Thread.currentThread();
            ClassLoader loader = thread.getContextClassLoader();
            dialogHost = null;
            thread.setContextClassLoader(WindowHost.class.getClassLoader());
            try (var scope = ShowSettingsUtil.suspendWindowHost()) {
                if (asynchronous) requestUpdate.run();
                else respond(null);
                if (!current.loop.enter()) throw new IllegalStateException("Could not start the dialog loop");
                if (!current.done) throw new IllegalStateException("Dialog loop ended before a decision");
            } finally {
                thread.setContextClassLoader(loader);
                dialogHost = previousHost;
            }
            return current.accepted;
        } catch (Exception failure) {
            throw new IllegalStateException(failure);
        } finally {
            if (panel != null) panel.stopValidation();
            modal = null;
            modalOwner = null;
            if (asynchronous) {
                try {
                    if (reply != null) {
                        snapshot();
                        respond(null);
                    }
                } catch (IOException failure) {
                    respond(failure);
                } finally {
                    requestUpdate.run();
                }
            }
        }
    }

    boolean awaitModalProgress(Project owner, CompletableFuture<?> completion, ProgressIndicator indicator) {
        if (owner != null && owner != project) return false;
        if (completion.isDone()) return true;
        if (modalOwner != null || settings != null || confirmation != null || closed) {
            indicator.cancel();
            throw new com.intellij.openapi.progress.ProcessCanceledException();
        }
        var loop = createModalLoop();
        var current = new ModalProgress(loop, indicator);
        var thread = Thread.currentThread();
        var previousLoader = thread.getContextClassLoader();
        var previousHost = dialogHost;
        cancelClipboard();
        modalProgress = current;
        modalOwner = this;
        completion.whenComplete((result, failure) -> SwingUtilities.invokeLater(loop::exit));
        try {
            if (reply != null) {
                snapshot();
                respond(null);
            } else requestUpdate.run();
            dialogHost = null;
            thread.setContextClassLoader(WindowHost.class.getClassLoader());
            try (var scope = ShowSettingsUtil.suspendWindowHost()) {
                if (!completion.isDone() && !loop.enter())
                    throw new IllegalStateException("Could not start the progress loop");
            }
            return true;
        } catch (Exception failure) {
            indicator.cancel();
            throw new IllegalStateException(failure);
        } finally {
            thread.setContextClassLoader(previousLoader);
            dialogHost = previousHost;
            modalProgress = null;
            modalOwner = null;
            requestUpdate.run();
        }
    }

    boolean awaitConfirmation(String title, String message, String acceptText, String cancelText) {
        return awaitDecision(title, message, acceptText, cancelText, null) != null;
    }

    String awaitInput(String title, String message, String initialValue, InputValidator validator) {
        var field = new JTextField(initialValue);
        field.getAccessibleContext().setAccessibleName(message);
        return awaitDecision(title, message, "OK", "Cancel", new TextInput(field, validator));
    }

    private String awaitDecision(String title, String message, String acceptText, String cancelText,
                                 TextInput input) {
        var selection = com.intellij.openapi.application.ServiceActionExecution.confirmationSelection(project);
        if (SwingUtilities.isEventDispatchThread()) {
            var loop = createModalLoop();
            return awaitOnEdt(new Confirmation(title, message, acceptText, cancelText, input,
                                               new CompletableFuture<>(), loop, selection));
        }
        var request = new Confirmation(title, message, acceptText, cancelText, input,
                                       new CompletableFuture<>(), null, selection);
        SwingUtilities.invokeLater(() -> openConfirmation(request));
        try {
            return request.answer().get();
        } catch (InterruptedException interrupted) {
            request.answer().complete(null);
            SwingUtilities.invokeLater(() -> resolveConfirmation(request, null));
            Thread.currentThread().interrupt();
            return null;
        } catch (ExecutionException impossible) {
            throw new IllegalStateException("Could not read the user's decision", impossible);
        }
    }

    boolean canOpenConfirmation() {
        return canOpenConfirmation(true);
    }

    private boolean canOpenConfirmation(boolean needsModalLoop) {
        // A worker in a different window can wait without nesting the EDT loop.
        return projected && isVisible() && !isDisposed() && confirmation == null
                && modal == null && settings == null && modalProgress == null
                && (!needsModalLoop || modalOwner == null);
    }

    private void openConfirmation(Confirmation request) {
        if (request.answer().isDone() || !canOpenConfirmation(request.loop() != null)
                || (request.selection() != null && !request.selection().getAsBoolean())) {
            request.answer().complete(null);
            return;
        }
        cancelClipboard();
        confirmation = request;
        requestUpdate.run();
    }

    private String awaitOnEdt(Confirmation request) {
        openConfirmation(request);
        if (request.answer().isDone()) return null;
        modalOwner = this;
        var thread = Thread.currentThread();
        var previousLoader = thread.getContextClassLoader();
        var previousHost = dialogHost;
        dialogHost = null;
        thread.setContextClassLoader(WindowHost.class.getClassLoader());
        try (var scope = ShowSettingsUtil.suspendWindowHost()) {
            // The input that opened this prompt is still awaiting its frame.
            if (reply != null) {
                snapshot();
                respond(null);
            }
            if (!request.loop().enter()) throw new IllegalStateException("Could not start the confirmation loop");
            return request.answer().getNow(null);
        } catch (Exception failure) {
            throw new IllegalStateException(failure);
        } finally {
            thread.setContextClassLoader(previousLoader);
            dialogHost = previousHost;
            modalOwner = null;
            resolveConfirmation(request, null);
        }
    }

    private void resolveConfirmation(Confirmation request, String value) {
        if (confirmation != request) return;
        confirmation = null;
        renderedConfirmation = null;
        request.answer().complete(value);
        if (request.loop() != null) request.loop().exit();
        requestUpdate.run();
    }

    private void renderConfirmation() throws IOException {
        unsupported = false;
        var request = confirmation;
        renderedConfirmation = request;
        write(0, request.title());
        write(1, request.message());
        TextInput input = request.input();
        if (input != null) textField(input.field());
        choice(request.acceptText(), !unsupported && (input == null || input.isValid()), () -> {
            if (confirmation != request || request.answer().isDone()) return;
            if (!currentConfirmationSelection(request.selection())) {
                resolveConfirmation(request, null);
            } else if (input == null) {
                resolveConfirmation(request, "");
            } else {
                boolean valid = input.canAccept();
                if (!currentConfirmationSelection(request.selection())) resolveConfirmation(request, null);
                else if (valid) resolveConfirmation(request, input.field().getText());
            }
        });
        choice(request.cancelText(), true, () -> resolveConfirmation(request, null));
    }

    private boolean projectedSelectionIsCurrent(BooleanSupplier selection) {
        return selection == null || (!isDisposed() && !hasPendingUpdates.getAsBoolean() && selection.getAsBoolean());
    }

    private boolean currentConfirmationSelection(BooleanSupplier selection) {
        if (selection != null) invalidateControls.getAsBoolean();
        return projectedSelectionIsCurrent(selection);
    }

    private boolean currentModalSelection(Modal current) {
        if (modal != current || current.done) return false;
        boolean selectionCurrent = currentConfirmationSelection(current.selection);
        if (modal != current || current.done) return false;
        if (!selectionCurrent) current.finish(false);
        return selectionCurrent;
    }

    void cancelModal() {
        if (modal != null) modal.finish(false);
        if (modalProgress != null) {
            modalProgress.indicator().cancel();
            modalProgress.loop().exit();
        }
        if (confirmation != null) resolveConfirmation(confirmation, null);
    }

    private void renderModal() throws IOException {
        var current = modal;
        renderedModal = current;
        unsupported = false;
        write(0, current.dialog.getTitle());
        render(current.form, 0);
        if (unsupported) write(1, "Some controls cannot be edited in this dialog.");
        var panel = current.form instanceof DialogPanel dialogPanel ? dialogPanel : null;
        if (current.validationRequested.getAndSet(false)) current.validation = null;
        var input = panel == null ? null : panel.inputValidation();
        if (input != null) write(1, input.message);
        if (current.validation != null && (input == null || !current.validation.equals(input.message)))
            write(1, current.validation);
        if (current.dialog.bridgeErrorText() != null
                && (input == null || !current.dialog.bridgeErrorText().equals(input.message)))
            write(1, current.dialog.bridgeErrorText());
        choice(current.dialog.getOKButtonText(), current.dialog.isOKActionEnabled()
                        && projectedSelectionIsCurrent(current.selection) && !unsupported && !DialogPanel.blocks(input),
               () -> {
                   if (!currentModalSelection(current) || !current.dialog.isOKActionEnabled()) return;
                   try {
                       if (panel != null) panel.validateInput();
                   } catch (DialogPanel.InvalidInput failure) {
                       current.validation = failure.getMessage();
                       return;
                   }
                   if (!currentModalSelection(current) || !current.dialog.isOKActionEnabled()) return;
                   current.validation = null;
                   if (current.apply.getAsBoolean() && !current.done) current.finish(true);
               });
        if (current.dialog.bridgeShowCancelButton())
            choice(current.dialog.getCancelButtonText(), true, () -> current.finish(false));
    }

    private void respond(Throwable failure) {
        var current = reply;
        reply = null;
        if (current != null) current.accept(failure);
    }


    private void openSettings(ShowSettingsUtil.Session session) {
        if (settings != null || modal != null || confirmation != null) throw new IllegalStateException("Another form is open");
        settings = session;
        validation = null;
        session.onClose(() -> {
            if (settings == session && !session.isAccepted()) {
                cancelSettingsChoice();
                settings = null;
                validation = null;
                requestUpdate.run();
            }
        });
    }

    void closeSettings() {
        cancelSettingsChoice();
        var current = settings;
        settings = null;
        validation = null;
        if (current != null && !current.isClosed()) current.cancel();
    }

    void close() {
        cancelClipboard();
        List<ActiveTask> unfinished;
        synchronized (progress) {
            closed = true;
            unfinished = List.copyOf(progress);
            progress.clear();
        }
        uiProjection.close();
        if (windowOwner != null) {
            windowOwner.detachWindow(this);
            windowOwner = null;
        }
        if (serviceView != null) serviceView.closeNativeMenu();
        for (var item : unfinished) {
            try { item.indicator().cancel(); }
            catch (RuntimeException | LinkageError failure) { reportBackgroundError.accept(failure); }
            finally { item.onClose().run(); }
        }
        notifications.clear();
        cancelModal();
        choiceWatches.values().forEach(ChoiceWatch::close);
        choiceWatches.clear();
        tableWatches.values().forEach(TableWatch::close);
        tableWatches.clear();
        progressBarWatches.values().forEach(ProgressBarWatch::close);
        progressBarWatches.clear();
        try {
            closeSettings();
        } finally {
            try {
                if (fileEditors != null) fileEditors.dispose();
            } finally {
                com.intellij.openapi.util.Disposer.dispose(manager);
            }
            controls.clear();
            projectedTables.clear();
            afterServiceRefresh.clear();
            textFields.clear();
        }
    }

    void enableSettingsChoices() {
        if (project.getBasePath() == null || isDisposed())
            throw new IllegalStateException("Settings file selection requires a live local project");
        settingsChoicesEnabled = true;
    }

    boolean deferSettingsFileChoice(com.intellij.openapi.fileChooser.FileChooserDescriptor descriptor,
                                    Project owner,
                                    com.intellij.util.Consumer<? super List<com.intellij.openapi.vfs.VirtualFile>> callback) {
        var current = settings;
        if (!settingsChoicesEnabled || !settingsChoiceDispatch || current == null || current != renderedSettings
                || current.isClosed() || owner != project || !current.owns(project) || !projected
                || !projectionInputCurrent || !visible || isDisposed()
                || !descriptor.isChooseFiles() || descriptor.isChooseFolders())
            return false;
        String title = descriptor.getTitle();
        if (title == null || title.isBlank()) title = "Choose Dictionary";
        if (title.getBytes(StandardCharsets.UTF_8).length > 512 || title.chars().anyMatch(Character::isISOControl))
            throw new IllegalArgumentException("Invalid settings chooser title");
        cancelSettingsChoice();
        settingsChoice = new SettingsChoice(SETTINGS_CHOICE_IDS.incrementAndGet(), current, title, descriptor, callback);
        return true;
    }

    boolean hasSettingsChoice(long token) {
        var choice = settingsChoice;
        return choice != null && choice.token() == token;
    }

    void finishSettingsChoice(long token, SettingsDictionaryFiles.Selection selected,
                              com.intellij.openapi.vfs.VirtualFile file, String failure) {
        var choice = settingsChoice;
        if (choice == null || choice.token() != token || settings == null || choice.session() != settings
                || settings.isClosed() || !projected || !projectionInputCurrent || !visible || isDisposed())
            throw new IllegalStateException("The settings file prompt has expired");
        settingsChoice = null;
        validation = failure;
        if (selected == null) return;
        try {
            if (file == null || !file.isValid() || !file.isInLocalFileSystem()
                    || !file.toNioPath().equals(selected.file()) || !choice.descriptor().isFileSelectable(file))
                throw new IllegalArgumentException("The selected dictionary is excluded by the chooser");
            choice.descriptor().validateSelectedFiles(new com.intellij.openapi.vfs.VirtualFile[]{file});
            if (choice.session() != settings || !projected || !visible || isDisposed()) return;
            settingsDictionary = new SettingsDictionaryFiles(project);
            settingsDictionary.recordConfirmedFile(selected);
            settingsSelection = selected;
            choice.callback().consume(List.of(file));
        } catch (Exception failureDuringChoice) {
            cancelSettingsChoice();
            validation = "The selected dictionary could not be added.";
        } catch (LinkageError failureDuringChoice) {
            cancelSettingsChoice();
            throw failureDuringChoice;
        }
    }

    private void cancelSettingsChoice() {
        settingsChoice = null;
        settingsSelection = null;
        settingsApplying = false;
        var approved = settingsDictionary;
        settingsDictionary = null;
        if (approved != null) approved.close();
    }

    private void applyWindowSettings(ShowSettingsUtil.Session current) {
        if (settingsSelection == null) {
            finishSettingsApply(current, null, null);
            return;
        }
        var approved = settingsDictionary;
        var selection = settingsSelection;
        var owner = Thread.currentThread().getContextClassLoader();
        settingsApplying = true;
        com.intellij.openapi.application.ApplicationManager.getApplication().executeOnPooledThread(() -> {
            boolean valid = false;
            try {
                selection.verifyCurrent();
                valid = true;
            } catch (IOException | SecurityException ignored) {
                // Refuse the draft if the confirmed file was deleted, replaced, or changed.
            } finally {
                boolean verified = valid;
                SwingUtilities.invokeLater(() -> {
                    var thread = Thread.currentThread();
                    var previous = thread.getContextClassLoader();
                    try {
                        thread.setContextClassLoader(owner);
                        if (current != settings || approved != settingsDictionary || selection != settingsSelection
                                || current.isClosed() || !projected || !visible || isDisposed()) return;
                        settingsApplying = false;
                        if (verified) finishSettingsApply(current, approved, selection);
                        else {
                            cancelSettingsChoice();
                            validation = "The selected dictionary changed. Select it again.";
                        }
                        requestUpdate.run();
                    } catch (RuntimeException | LinkageError failure) {
                        reportBackgroundError.accept(failure);
                    } finally {
                        thread.setContextClassLoader(previous);
                    }
                });
            }
        });
    }

    private void finishSettingsApply(ShowSettingsUtil.Session current, SettingsDictionaryFiles approved,
                                     SettingsDictionaryFiles.Selection selection) {
        try {
            current.apply();
            // Applied settings can rename a service without publishing an event.
            if (serviceView != null) serviceView.requestRefresh();
            settings = null;
            if (approved != null) {
                String path = selection.file().toString();
                var preferences = com.intellij.openapi.application.ApplicationManager.projectServiceIfCreated(
                        com.intellij.spellchecker.settings.SpellCheckerSettings.class, project);
                if (preferences != null && preferences.getCustomDictionariesPaths().contains(path))
                    approved.afterSuccessfulApply(selection,
                            () -> com.intellij.spellchecker.SpellCheckerManager.getInstance(project).loadDictionary(path));
            }
        } catch (ConfigurationException error) {
            validation = error.getMessage() == null ? "Invalid settings" : error.getMessage();
        } finally {
            cancelSettingsChoice();
        }
    }

    private void renderSettings() throws IOException {
        var current = settings;
        unsupported = false;
        write(0, current.title());
        render(current.form(), 0);
        var input = current.form() instanceof DialogPanel panel ? panel.inputValidation() : null;
        if (input != null) write(1, input.message);
        if (validation != null && (input == null || !validation.equals(input.message))) write(1, validation);
        if (unsupported) write(1, "Some fields cannot be edited in this window. Apply is unavailable.");
        choice("Apply", !unsupported && settingsChoice == null && !settingsApplying && !DialogPanel.blocks(input),
                () -> applyWindowSettings(current));
        choice("Cancel", true, this::closeSettings);
        if (settingsChoicesEnabled && current.owns(project)) {
            choice("Reset", true, () -> {
                cancelSettingsChoice();
                validation = null;
                current.reset();
            });
        }
        renderedSettings = current;
    }

    private static final int TEXT_VIEW_LIMIT = 48 * 1024;
    private static final int TEXT_VIEWS_PER_FRAME = 128 * 1024;
    private static final byte[] OMITTED_TEXT = "… earlier text omitted …\n".getBytes(StandardCharsets.UTF_8);
    private int textViewBytes;
    private int rows;
    private int bytes;

    WindowHost(String id, Project project, DataOutputStream out) {
        this.id = id;
        stripeTitle = () -> id;
        this.project = project;
        this.response = out;
        this.manager = new ContentManagerImpl(() -> false, false, project, uiProjection::retire);
    }
    private volatile ToolWindowAnchor anchor = ToolWindowAnchor.LEFT;
    public ToolWindowAnchor getAnchor() { return anchor; }
    public void setAnchor(ToolWindowAnchor value, Runnable callback) {
        anchor = java.util.Objects.requireNonNull(value);
        if (callback != null) callback.run();
    }
    @Override public ToolWindowType getType() { return ToolWindowType.DOCKED; }
    @Override public void setType(ToolWindowType type, Runnable callback) {
        if (type != getType()) throw new UnsupportedOperationException("Unsupported tool window type: " + type);
        if (callback != null) callback.run();
    }
    public String getId() { return id; }
    private volatile String title = "";
    private volatile Icon icon;
    public JComponent getComponent() { return manager.getComponent(); }
    @Override public Icon getIcon() { return icon; }
    @Override public void setIcon(Icon value) { icon = value; }
    public String getTitle() { return title; }
    public void setTitle(String value) { title = java.util.Objects.requireNonNull(value); }
    private volatile Supplier<String> stripeTitle;
    private volatile Supplier<String> shortTitle;
    private volatile String helpId;
    private ActionToolbar gear, titleActions;

    @Override public void setAdditionalGearActions(ActionGroup group) {
        if (group == null) {
            gear = null;
            return;
        }
        var toggle = new ActionGroup("Window actions", true) {
            @Override
            public AnAction[] getChildren(AnActionEvent event) { return group.getChildren(event); }
        };
        gear = windowToolbar(new DefaultActionGroup(toggle));
    }

    @Override public void setTitleActions(List<? extends AnAction> actions) {
        titleActions = actions.isEmpty() ? null : windowToolbar(new DefaultActionGroup(actions));
    }

    private ActionToolbar windowToolbar(ActionGroup actions) {
        var toolbar = ActionManager.getInstance().createActionToolbar("ToolWindowTitle", actions, true);
        toolbar.setTargetComponent(getComponent());
        return toolbar;
    }

    public String getStripeTitle() { return stripeTitle.get(); }
    public Supplier<String> getStripeTitleProvider() { return stripeTitle; }
    public void setStripeTitle(String title) {
        java.util.Objects.requireNonNull(title);
        stripeTitle = () -> title;
    }
    public void setStripeTitleProvider(Supplier<String> provider) {
        stripeTitle = java.util.Objects.requireNonNull(provider);
    }
    public Supplier<String> getStripeShortTitleProvider() { return shortTitle; }
    public void setStripeShortTitleProvider(Supplier<String> provider) {
        shortTitle = java.util.Objects.requireNonNull(provider);
    }
    public void setHelpId(String value) { helpId = java.util.Objects.requireNonNull(value); }
    public String getHelpId() { return helpId; }
    public Project getProject() { return project; }
    private boolean available = true, visible = true, stripe = true, active;
    public boolean isAvailable() { return available; }
    public boolean isVisible() { return visible; }
    @Override public boolean isDisposed() { return closed || project.isDisposed(); }
    public boolean isActive() { return active; }
    public boolean isShowStripeButton() { return stripe; }
    public void setShowStripeButton(boolean show) { stripe = show; }
    public void setAvailable(boolean value) {
        available = value;
        if (!value) hide(null);
    }
    public void show(Runnable callback) {
        boolean wasVisible = visible;
        visible = available && !isDisposed();
        if (visible && !wasVisible) {
            publishShown();
            requestUpdate.run();
        }
        if (callback != null) callback.run();
    }
    private void publishShown() {
        project.getMessageBus().syncPublisher(com.intellij.openapi.wm.ex.ToolWindowManagerListener.TOPIC)
                .toolWindowShown(this);
    }
    public void hide(Runnable callback) {
        visible = active = false;
        cancelSettingsChoice();
        cancelClipboard();
        if (confirmation != null) resolveConfirmation(confirmation, null);
        uiProjection.hide();
        if (serviceView != null) serviceView.closeNativeMenu();
        requestUpdate.run();
        if (callback != null) callback.run();
    }
    public void activate(Runnable callback) {
        active = available && !isDisposed();
        show(callback);
    }
    private Content attachedEditor;

    // The host sends these immutable strings to GPUI. They never need a
    // Swing text document, font layout, scroll pane or selection model.
    private static final class SnapshotText extends JComponent {
        private final String text;

        SnapshotText(String text) {
            this.text = text == null ? "" : text;
        }
    }

    private static final class EditorPanel extends JPanel implements DataProvider {
        private final EditorSnapshot editor;

        EditorPanel(EditorSnapshot editor) {
            super(new BorderLayout());
            this.editor = editor;
        }

        @Override public Object getData(String id) { return editor.getData(id); }
    }

    void attachEditor(Bridge.EditorInput snapshot) {
        if (modal != null || modalProgress != null || confirmation != null || settings != null)
            throw new IllegalStateException("Close the current dialog before attaching an editor");
        if (attachedEditor != null && manager.getIndexOfContent(attachedEditor) >= 0
                && !manager.removeContent(attachedEditor, true))
            throw new IllegalStateException("Could not close the attached editor");

        var editor = snapshot.create(project, false);
        var panel = new EditorPanel(editor);
        panel.add(new SnapshotText(editor.getDocument().getText()), BorderLayout.CENTER);
        var actions = ActionManager.getInstance();
        var toolbars = new JPanel(new GridLayout(0, 1));
        for (String id : List.of("EditorContextBarMenu", "EditorPopupMenu")) {
            var group = actions.getPlatformActionGroup(id, "Editor actions");
            if (group == null) continue;
            var toolbar = actions.createActionToolbar(id, group, true);
            toolbar.setTargetComponent(panel);
            toolbars.add(toolbar.getComponent());
        }
        panel.add(toolbars, BorderLayout.NORTH);
        var close = new JButton("Close attached editor");
        panel.add(close, BorderLayout.SOUTH);
        var content = manager.getFactory().createContent(panel, "Editor · " + snapshot.file().name, false);
        content.setDisposer(() -> {
            editor.detach();
            if (attachedEditor == content) attachedEditor = null;
        });
        close.addActionListener(event -> {
            manager.removeContent(content, true);
            requestUpdate.run();
        });
        attachedEditor = content;
        manager.addContent(content);
        requestUpdate.run();
    }

    private Content comparison;

    void showComparison(String title, String leftTitle, String leftText, String rightTitle, String rightText) {
        if (comparison != null && manager.getIndexOfContent(comparison) >= 0
                && !manager.removeContent(comparison, true))
            throw new IllegalStateException("Could not close the existing comparison");
        var pair = new JPanel(new GridLayout(1, 2));
        pair.add(comparisonSide("Left · " + leftTitle, leftText));
        pair.add(comparisonSide("Right · " + rightTitle, rightText));
        var panel = new JPanel(new BorderLayout());
        panel.add(pair, BorderLayout.CENTER);
        var close = new JButton("Close comparison");
        panel.add(close, BorderLayout.SOUTH);
        var content = manager.getFactory().createContent(panel, title, false);
        content.setDisposer(() -> {
            if (comparison == content) comparison = null;
        });
        close.addActionListener(event -> {
            manager.removeContent(content, true);
            requestUpdate.run();
        });
        comparison = content;
        manager.addContent(content);
        requestUpdate.run();
    }

    private static JPanel comparisonSide(String title, String text) {
        var side = new JPanel(new BorderLayout());
        side.add(new JLabel(title), BorderLayout.NORTH);
        side.add(new SnapshotText(text), BorderLayout.CENTER);
        return side;
    }

    private final ContentManager manager;
    public ContentManager getContentManager() { return manager; }

    private void write(int type, String text) throws IOException {
        writeBytes(type, (text == null ? "" : text).getBytes(StandardCharsets.UTF_8));
    }

    private void writeBytes(int type, byte[] value) throws IOException {
        if (++rows > FRAME_RECORD_LIMIT || (bytes += value.length) > FRAME_PAYLOAD_LIMIT)
            throw new IOException("Window exceeds display limits");
        out.writeByte(type);
        out.writeInt(value.length);
        out.write(value);
    }

    @FunctionalInterface
    private interface TextTail {
        String read(int start, int length) throws BadLocationException;
    }

    private void renderReadOnlyText(JTextComponent view) throws IOException {
        var document = view.getDocument();
        renderReadOnlyText(document.getLength(), document::getText);
    }

    private void renderReadOnlyText(int length, TextTail source) throws IOException {
        int budget = Math.min(TEXT_VIEW_LIMIT, TEXT_VIEWS_PER_FRAME - textViewBytes);
        if (length == 0) {
            write(1, "");
            return;
        }
        if (budget <= OMITTED_TEXT.length) {
            writeBytes(1, OMITTED_TEXT);
            return;
        }
        // Every tab is projected into the same frame. Preserve each visible tail
        // without reading an unbounded document or consuming the control budget.
        int start = Math.max(0, length - budget);
        byte[] data;
        try {
            var tail = source.read(start, length - start);
            if (start > 0 && Character.isLowSurrogate(tail.charAt(0))) tail = tail.substring(1);
            data = tail.getBytes(StandardCharsets.UTF_8);
        } catch (BadLocationException failure) {
            throw new IOException("Could not read the text view", failure);
        }
        if (start > 0 || data.length > budget) {
            int from = Math.max(0, data.length - (budget - OMITTED_TEXT.length));
            while (from < data.length && (data[from] & 0xC0) == 0x80) from++;
            byte[] output = new byte[OMITTED_TEXT.length + data.length - from];
            System.arraycopy(OMITTED_TEXT, 0, output, 0, OMITTED_TEXT.length);
            System.arraycopy(data, from, output, OMITTED_TEXT.length, data.length - from);
            data = output;
        }
        textViewBytes += data.length;
        writeBytes(1, data);
    }

    private static String displayText(Component renderer, Object value) {
        var text = new java.util.StringJoiner(" ");
        collectRendererText(renderer, text, 0);
        return text.length() == 0 ? String.valueOf(value) : text.toString();
    }

    private static void collectRendererText(Component component, java.util.StringJoiner text, int depth) {
        if (depth > 16 || component == null || !component.isVisible()) return;
        String label = null;
        if (component instanceof com.intellij.ui.CheckboxTree.CheckboxTreeCellRenderer checkbox) {
            collectRendererText(checkbox.getTextRenderer(), text, depth + 1);
        } else if (component instanceof com.intellij.ui.SimpleColoredComponent colored) {
            label = colored.getCharSequence(false).toString();
        } else if (component instanceof JLabel renderedLabel) {
            label = renderedLabel.getText();
        } else if (component instanceof AbstractButton button) {
            label = button.getText();
        } else if (component instanceof Container container) {
            for (var child : container.getComponents()) collectRendererText(child, text, depth + 1);
        }
        if (label != null && !label.isBlank()) text.add(label);
    }

    // Use the ordinary button protocol so a tree can coexist with other controls in a tab.
    private void choice(String label, boolean enabled, Runnable choose) throws IOException {
        registerChoice(enabled, choose);
        write(enabled ? 5 : 6, label);
    }

    private void registerChoice(boolean enabled, Runnable choose) {
        controls.add(mode -> {
            if (!enabled || mode != 0) throw new IllegalStateException("Invalid choice");
            choose.run();
        });
    }

    private void writeTypedToggle(String label, boolean enabled, boolean checked, boolean radio) throws IOException {
        int flags = (enabled ? 1 : 0) | (checked ? 2 : 0) | (radio ? 4 : 0);
        write(20, (char)flags + label);
    }

    private void renderTable(JTable table) throws IOException {
        var watch = tableWatches.computeIfAbsent(table, TableWatch::new);
        watch.visible = true;
        if (table.getRowCount() == 0) {
            if (table instanceof com.intellij.ui.table.JBTable view)
                write(2, view.getEmptyText().getText());
            return;
        }
        int start = rows;
        long revision = watch.revision.get();
        boolean projectTable = structuredTables && modal == null && settings == null && confirmation == null
                && modalProgress == null && table.getColumnCount() > 0 && table.getColumnCount() <= TABLE_COLUMN_LIMIT
                && table.getRowCount() <= TABLE_ROW_LIMIT && projectedTableBytes < TABLE_PAYLOAD_LIMIT;
        var projection = projectTable ? new ArrayList<ProjectedRow>() : null;
        var columns = new ArrayList<String>(table.getColumnCount());
        for (int column = 0; column < table.getColumnCount(); column++) columns.add(table.getColumnName(column));
        write(2, String.join(" | ", columns));
        var model = table.getModel();
        for (int row = 0; row < table.getRowCount(); row++) {
            int selectedRow = row;
            int modelRow = table.convertRowIndexToModel(row);
            boolean selected = table.isRowSelected(row);
            var cells = new ArrayList<String>(table.getColumnCount());
            var values = new ArrayList<Object>(table.getColumnCount());
            for (int column = 0; column < table.getColumnCount(); column++) {
                var value = table.getValueAt(row, column);
                values.add(value);
                var cell = table.getCellRenderer(row, column)
                    .getTableCellRendererComponent(table, value, selected, false, row, column);
                cells.add(value == null ? displayText(cell, "") : displayText(cell, value));
            }
            String label = (selected ? "✓ " : "") + String.join(" | ", cells);
            Runnable select = null;
            if (!table.isEnabled() || !table.getRowSelectionAllowed()) {
                write(2, label);
            } else {
                select = () -> {
                    if (table.getModel() != model || selectedRow >= table.getRowCount()
                            || table.convertRowIndexToModel(selectedRow) != modelRow
                            || table.getColumnCount() != values.size())
                        throw new IllegalStateException("Table row changed");
                    for (int column = 0; column < values.size(); column++)
                        if (!java.util.Objects.equals(table.getValueAt(selectedRow, column), values.get(column)))
                            throw new IllegalStateException("Table row changed");
                    if (table.isEnabled() && table.getRowSelectionAllowed())
                        table.setRowSelectionInterval(selectedRow, selectedRow);
                };
                choice(label, true, select);
            }
            if (projection != null) projection.add(new ProjectedRow(cells, selected, select));
        }
        if (projection != null && watch.revision.get() == revision)
            projectTable(table, watch, model, revision, start, columns, projection);
        var source = com.intellij.util.EditSourceOnEnterKeyHandler.sourceAction(table);
        if (source != null && table.getSelectedRow() >= 0) {
            var root = controlRoot(table);
            choice("Open source", source.isEnabled(), () -> {
                if (structuredTables && (watch.revision.get() != revision || !visibleUnder(table, root))) return;
                if (table.getModel() != model || !table.isEnabled() || !source.isEnabled())
                    throw new IllegalStateException("Select a current source location");
                source.actionPerformed(new java.awt.event.ActionEvent(table,
                        java.awt.event.ActionEvent.ACTION_PERFORMED, "Open source"));
            });
        }
    }

    private static boolean canSort(JTable table, RowSorter<?> sorter, int modelColumn) {
        return table.isEnabled() && table.getTableHeader() != null && table.getTableHeader().isEnabled()
                && sorter instanceof DefaultRowSorter<?, ?> ordered && ordered.isSortable(modelColumn);
    }

    private static boolean writeTableText(DataOutputStream data, ByteArrayOutputStream payload, String value)
            throws IOException {
        var text = String.valueOf(value).getBytes(StandardCharsets.UTF_8);
        if (text.length > 4096 || payload.size() + 2 + text.length > TABLE_PAYLOAD_LIMIT) return false;
        data.writeShort(text.length);
        data.write(text);
        return true;
    }

    private void projectTable(JTable table, TableWatch watch, TableModel model, long revision, int start,
                              List<String> columns, List<ProjectedRow> tableRows) throws IOException {
        var root = controlRoot(table);
        var sorter = table.getRowSorter();
        var keys = sorter == null ? List.<RowSorter.SortKey>of() : List.copyOf(sorter.getSortKeys());
        long token = TABLE_SEQUENCE.incrementAndGet();
        var payload = new ByteArrayOutputStream();
        var data = new DataOutputStream(payload);
        var modelColumns = new int[columns.size()];
        var sortableColumns = new boolean[columns.size()];
        data.writeLong(token);
        data.writeShort(start);
        data.writeShort(tableRows.size());
        data.writeByte(columns.size());
        for (int column = 0; column < columns.size(); column++) {
            int modelColumn = table.convertColumnIndexToModel(column);
            modelColumns[column] = modelColumn;
            sortableColumns[column] = canSort(table, sorter, modelColumn);
            int flags = sortableColumns[column] ? 1 : 0;
            for (var key : keys) {
                if (key.getColumn() == modelColumn) {
                    if (key.getSortOrder() == SortOrder.ASCENDING) flags |= 2;
                    if (key.getSortOrder() == SortOrder.DESCENDING) flags |= 4;
                    break;
                }
            }
            data.writeByte(flags);
            if (!writeTableText(data, payload, columns.get(column))) return;
        }
        for (var row : tableRows) {
            data.writeByte((row.selected() ? 1 : 0) | (row.select() == null ? 0 : 2));
            for (var cell : row.cells())
                if (!writeTableText(data, payload, cell)) return;
        }
        if (projectedTableBytes + payload.size() > TABLE_PAYLOAD_LIMIT) return;
        projectedTableBytes += payload.size();
        projectedTables.add(new TableProjection(token, payload.toByteArray(), command -> {
            if (tableWatches.get(table) != watch || watch.revision.get() != revision
                    || table.getModel() != model || table.getRowSorter() != sorter || !visibleUnder(table, root)
                    || table.getColumnCount() != modelColumns.length) return;
            for (int i = 0; i < modelColumns.length; i++)
                if (table.convertColumnIndexToModel(i) != modelColumns[i]) return;
            if (command >= 512) {
                int column = command - 512;
                if (column < modelColumns.length && sortableColumns[column]
                        && canSort(table, sorter, modelColumns[column])
                        && sorter.getSortKeys().equals(keys)) sorter.toggleSortOrder(modelColumns[column]);
            } else if (command >= 0 && command < tableRows.size()) {
                var select = tableRows.get(command).select();
                if (select != null) select.run();
            }
        }));
    }

    private static void collectRendererActions(Component cell,
            List<com.intellij.ui.SimpleColoredComponent.ActionFragment> actions, int depth) {
        if (depth > 16 || cell == null || !cell.isVisible() || !cell.isEnabled()) return;
        if (cell instanceof com.intellij.ui.SimpleColoredComponent colored) {
            actions.addAll(colored.getActionFragments());
        } else if (cell instanceof Container container) {
            for (var child : container.getComponents()) collectRendererActions(child, actions, depth + 1);
        }
    }

    private static boolean hasListLinkListener(JList<?> list) {
        // ClickListener installs an adapter for clicks. Its link delegate handles mouse motion directly.
        for (var listener : list.getMouseMotionListeners())
            if (listener instanceof com.intellij.openapi.vcs.changes.issueLinks.LinkMouseListenerBase<?>) return true;
        return false;
    }

    private static com.intellij.ui.SimpleColoredComponent.ActionFragment singleListLink(Component cell, int depth) {
        if (depth > 16 || cell == null || !cell.isVisible() || !cell.isEnabled()) return null;
        if (cell instanceof com.intellij.ui.SimpleColoredComponent colored)
            return colored.getSingleActionFragment();
        if (!(cell instanceof Container container)) return null;
        Component content = null;
        for (var child : container.getComponents()) {
            if (!child.isVisible()) continue;
            if (content != null) return null;
            content = child;
        }
        return singleListLink(content, depth + 1);
    }

    private <T> void renderList(JList<T> list) throws IOException {
        var watch = choiceWatches.computeIfAbsent(list, ChoiceWatch::new);
        watch.visible = true;
        long revision = watch.revision.get();
        var model = list.getModel();
        if (model.getSize() == 0) {
            if (list instanceof JBList<?> view && view.isEmpty()) {
                var text = view.getEmptyText().getText();
                if (!text.isBlank()) write(2, text);
            }
            return;
        }
        var renderer = list.getCellRenderer();
        var root = controlRoot(list);
        boolean hasLinkListener = hasListLinkListener(list);
        for (int i = 0; i < model.getSize(); i++) {
            int index = i;
            T value = model.getElementAt(i);
            boolean selected = list.isSelectedIndex(i);
            Component cell = renderer == null ? null :
                renderer.getListCellRendererComponent(list, value, i, selected, false);
            String label = displayText(cell, value);
            if (!list.isEnabled()) {
                write(2, label);
                continue;
            }
            var link = hasLinkListener ? singleListLink(cell, 0) : null;
            var actions = new ArrayList<com.intellij.ui.SimpleColoredComponent.ActionFragment>();
            if (link == null) collectRendererActions(cell, actions, 0);
            BooleanSupplier currentRow = () -> choiceWatches.get(list) == watch && watch.revision.get() == revision
                    && list.isEnabled() && visibleUnder(list, root)
                    && list.getModel() == model && list.getCellRenderer() == renderer
                    && index < model.getSize() && model.getElementAt(index) == value;
            if (link != null) {
                // A primary click on the only text fragment selects the row and follows its link.
                var expectedLabel = link.label();
                BooleanSupplier current = () -> currentRow.getAsBoolean() && hasListLinkListener(list);
                choice((selected ? "✓ " : "") + expectedLabel, true, () -> {
                    if (!current.getAsBoolean()) return;
                    var live = singleListLink(renderer.getListCellRendererComponent(
                            list, value, index, list.isSelectedIndex(index), false), 0);
                    if (live == null || !expectedLabel.equals(live.label()) || !current.getAsBoolean()) return;
                    if (!list.isSelectedIndex(index)) {
                        list.setSelectedIndex(index);
                        if (!current.getAsBoolean() || !list.isSelectedIndex(index)) return;
                        live = singleListLink(renderer.getListCellRendererComponent(list, value, index, true, false), 0);
                    }
                    if (live != null && expectedLabel.equals(live.label()) && current.getAsBoolean())
                        live.action().run();
                });
                continue;
            }
            choice((selected ? "✓ " : "") + label, cell == null || cell.isEnabled(), () -> {
                if (!currentRow.getAsBoolean()) throw new IllegalStateException("List entry changed");
                var liveCell = renderer == null ? null :
                    renderer.getListCellRendererComponent(list, value, index, list.isSelectedIndex(index), false);
                if (!currentRow.getAsBoolean() || (liveCell != null && !liveCell.isEnabled()))
                    throw new IllegalStateException("List entry changed");
                list.setSelectedIndex(index);
            });
            if (actions.isEmpty()) continue;
            var actionLabels = actions.stream().map(com.intellij.ui.SimpleColoredComponent.ActionFragment::label).toList();
            for (int j = 0; j < actionLabels.size(); j++) {
                int actionIndex = j;
                choice(actionLabels.get(j), true, () -> {
                    if (!currentRow.getAsBoolean() || (hasLinkListener && !hasListLinkListener(list))) return;
                    var updated = renderer.getListCellRendererComponent(
                            list, value, index, list.isSelectedIndex(index), false);
                    var current = new ArrayList<com.intellij.ui.SimpleColoredComponent.ActionFragment>();
                    collectRendererActions(updated, current, 0);
                    if (!currentRow.getAsBoolean() || current.size() != actionLabels.size()) return;
                    for (int k = 0; k < actionLabels.size(); k++)
                        if (!actionLabels.get(k).equals(current.get(k).label())) return;
                    current.get(actionIndex).action().run();
                });
            }
        }
    }

    private void renderTree(JTree tree) throws IOException {
        if (tree.getRowCount() == 0 && tree instanceof com.intellij.ui.treeStructure.SimpleTree simple
                && !simple.getEmptyText().getText().isBlank()) {
            write(1, simple.getEmptyText().getText());
            return;
        }
        var model = tree.getModel();
        var renderer = tree.getCellRenderer();
        for (int row = 0; row < tree.getRowCount(); row++) {
            var path = tree.getPathForRow(row);
            if (path == null) continue;
            Object node = path.getLastPathComponent();
            boolean leaf = model.isLeaf(node);
            boolean expanded = tree.isExpanded(path);
            boolean selected = tree.isPathSelected(path);
            Component cell = renderer == null ? null :
                renderer.getTreeCellRendererComponent(tree, node, selected, expanded, leaf, row, false);
            int level = path.getPathCount() - (tree.isRootVisible() ? 1 : 2);
            String prefix = "  ".repeat(Math.max(0, Math.min(32, level)))
                + (leaf ? "" : expanded ? "▾ " : "▸ ") + (selected ? "✓ " : "");
            if (tree instanceof com.intellij.ui.CheckboxTreeBase checkboxTree
                    && node instanceof com.intellij.ui.CheckedTreeNode checkedNode) {
                String indent = "  ".repeat(Math.max(0, Math.min(32, level)));
                String label = displayText(cell, node);
                boolean enabled = tree.isEnabled() && checkedNode.isEnabled();
                boolean checked = checkedNode.isChecked();
                Runnable change = () -> {
                    if (!tree.isEnabled() || !checkedNode.isEnabled()
                            || tree.getModel() != model || tree.getRowForPath(path) < 0)
                        throw new IllegalStateException("Tree entry changed");
                    // A change since this frame must not invert the choice the user saw.
                    if (checkedNode.isChecked() == checked) checkboxTree.setNodeState(checkedNode, !checked);
                };
                if (typedToggleControls) {
                    registerChoice(enabled, change);
                    writeTypedToggle(indent + label, enabled, checked, false);
                } else {
                    choice(indent + (checked ? "☑ " : "☐ ") + label, enabled, change);
                }
                if (leaf) continue;
            }
            choice(prefix + displayText(cell, node), tree.isEnabled() && (cell == null || cell.isEnabled()), () -> {
                if (!tree.isEnabled() || tree.getModel() != model || tree.getRowForPath(path) < 0)
                    throw new IllegalStateException("Tree entry changed");
                tree.setSelectionPath(path);
                if (!leaf) {
                    if (tree.isExpanded(path)) tree.collapsePath(path);
                    else tree.expandPath(path);
                }
            });
        }
    }

    private void textField(JTextField field) throws IOException {
        String value = field.getText();
        if (value.getBytes(StandardCharsets.UTF_8).length > 4096 || value.indexOf('\0') >= 0) {
            renderedComponents.remove(field);
            unsupported = true;
            write(7, "Oversized text field");
            return;
        }
        renderedComponents.add(field);
        String label = field.getAccessibleContext().getAccessibleName();
        if (label == null || label.isBlank()) label = field.getToolTipText();
        if (label == null || label.isBlank()) label = "Text";
        label = label.replace('\0', ' ');
        boolean enabled = field.isEnabled() && field.isEditable();
        boolean identified = enabled && modalDraftIdentity && renderedModal != null;
        textFields.put(controls.size(), new RenderedTextField(field, identified ? value : null));
        controls.add(mode -> { throw new IllegalStateException("Expected a text edit"); });
        String state = enabled ? "1\0" : "0\0";
        if (identified) {
            long id = renderedModal.fieldIds.computeIfAbsent(field, ignored ->
                    nextModalFieldId = Math.incrementExact(nextModalFieldId));
            state = "2\0" + id + "\0";
        }
        write(18, state + label + "\0" + value);
    }

    private boolean setText(int index, String value) {
        var rendered = textFields.get(index);
        if (rendered == null || !rendered.field().isEditable() || !rendered.field().isEnabled())
            throw new IllegalStateException("Text field is unavailable");
        if (value.indexOf('\0') >= 0 || value.indexOf('\r') >= 0 || value.indexOf('\n') >= 0)
            throw new IllegalArgumentException("Expected a single-line text value");
        var field = rendered.field();
        // An update can change the document before the native client has fetched the next frame.
        // Return a fresh frame without overwriting the plugin's newer value.
        if (rendered.modalValue() != null && !rendered.modalValue().equals(field.getText())) return false;
        field.setText(value);
        return true;
    }

    private void renderComboBox(JComboBox<?> combo) throws IOException {
        choiceWatches.computeIfAbsent(combo, ChoiceWatch::new).visible = true;
        if (combo.isEditable() && combo.getEditor().getEditorComponent() instanceof JTextField field)
            textField(field);

        var model = combo.getModel();
        for (int index = 0; index < model.getSize(); index++) {
            int option = index;
            Object item = model.getElementAt(index);
            var view = combo.getRenderer();
            @SuppressWarnings("unchecked") var renderer = (ListCellRenderer<Object>) view;
            var rendered = renderer.getListCellRendererComponent(new JList<>(), item, index, false, false);
            String label = (index == combo.getSelectedIndex() ? "✓ " : "") + displayText(rendered, item);
            choice(label, combo.isEnabled(), () -> {
                if (!combo.isEnabled() || combo.getModel() != model || option >= model.getSize()
                        || !java.util.Objects.equals(item, model.getElementAt(option)))
                    throw new IllegalStateException("Select from the current options");
                combo.setSelectedIndex(option);
                // A popup selection also configures the editable field. Some models change
                // their selection without a ListDataEvent that would update the editor.
                if (combo.isEditable() && combo.getModel() == model && combo.getEditor() != null) {
                    combo.configureEditor(combo.getEditor(), combo.getSelectedItem());
                }
            });
        }
    }

    private record HtmlLink(String label, String target) {}
    private record HtmlSnapshot(String text, List<HtmlLink> links) {}

    // Swing can load HTML on a background thread. LeafIterator walks a live tree,
    // so text, labels and targets must all come from one document revision.
    private static HtmlSnapshot readHtml(HTMLDocument document, boolean includeLinks) throws IOException {
        document.readLock();
        try {
            if (document.getLength() > 262144) throw new IOException("Rich text is too large");
            String text = document.getText(0, document.getLength()).strip();
            if (!includeLinks) return new HtmlSnapshot(text, List.of());
            var links = new ArrayList<HtmlLink>();
            for (var link = document.getIterator(HTML.Tag.A); link.isValid(); link.next()) {
                var href = link.getAttributes().getAttribute(HTML.Attribute.HREF);
                if (!(href instanceof String target) || target.isBlank()) continue;
                if (links.size() >= 512) throw new IOException("Too many rich text links");
                String label = document.getText(link.getStartOffset(),
                        link.getEndOffset() - link.getStartOffset()).strip();
                links.add(new HtmlLink(label.isEmpty() ? target : label, target));
            }
            return new HtmlSnapshot(text, links);
        } catch (BadLocationException error) {
            throw new IOException("Cannot read rich text", error);
        } finally {
            document.readUnlock();
        }
    }

    private void renderHtml(JEditorPane editor, HTMLDocument document) throws IOException {
        var snapshot = readHtml(document, editor.getHyperlinkListeners().length != 0);
        if (!snapshot.text().isEmpty()) write(1, snapshot.text());
        for (HtmlLink link : snapshot.links()) {
            choice(link.label(), editor.isEnabled(), () -> activateHtmlLink(editor, document, link));
        }
    }

    private void activateHtmlLink(JEditorPane editor, HTMLDocument document, HtmlLink link) {
        if (editor.getDocument() != document || !editor.isEnabled())
            throw new IllegalStateException("Select a link from the current view");
        try {
            if (!readHtml(document, true).links().contains(link))
                throw new IllegalStateException("Select a link from the current view");
        } catch (IOException error) {
            throw new UncheckedIOException(error);
        }
        // A hyperlink listener may edit the document synchronously.
        String target = link.target();
        java.net.URL url = null;
        try {
            url = java.net.URI.create(target).toURL();
        } catch (IllegalArgumentException | java.net.MalformedURLException ignored) {
            // Callbacks can use non-URL link identifiers.
        }
        editor.fireHyperlinkUpdate(new HyperlinkEvent(editor, HyperlinkEvent.EventType.ACTIVATED, url, target));
    }

    static String buttonLabel(AbstractButton button) {
        String label = plainButtonLabel(button.getText());
        if (!label.isEmpty()) return label;
        var accessibility = button.getAccessibleContext();
        if (accessibility != null) {
            label = plainButtonLabel(accessibility.getAccessibleName());
            if (!label.isEmpty()) return label;
            label = plainButtonLabel(accessibility.getAccessibleDescription());
            if (!label.isEmpty()) return label;
        }
        // A custom accessible description can mask the Swing tooltip fallback.
        return plainButtonLabel(button.getToolTipText());
    }

    private static String plainButtonLabel(String value) {
        if (value == null || value.isBlank()) return "";
        String stripped = value.strip();
        if (!stripped.regionMatches(true, 0, "<html", 0, 5)) return value;
        if (stripped.length() > FRAME_PAYLOAD_LIMIT) return "";

        // Consume text tokens only. A tooltip is never loaded as an HTML view.
        var text = new StringBuilder();
        try {
            new ParserDelegator().parse(new StringReader(stripped), new HTMLEditorKit.ParserCallback() {
                private int hiddenDepth;

                private boolean hidden(HTML.Tag tag) {
                    return tag == HTML.Tag.HEAD || tag == HTML.Tag.SCRIPT || tag == HTML.Tag.STYLE;
                }

                @Override public void handleText(char[] data, int position) {
                    if (hiddenDepth == 0) text.append(data);
                }

                @Override public void handleStartTag(HTML.Tag tag, MutableAttributeSet attributes, int position) {
                    if (hidden(tag)) hiddenDepth++;
                    else if (hiddenDepth == 0 && tag.breaksFlow()) text.append(' ');
                }

                @Override public void handleEndTag(HTML.Tag tag, int position) {
                    if (hidden(tag)) hiddenDepth = Math.max(0, hiddenDepth - 1);
                    else if (hiddenDepth == 0 && tag.breaksFlow()) text.append(' ');
                }

                @Override public void handleSimpleTag(HTML.Tag tag, MutableAttributeSet attributes, int position) {
                    if (hiddenDepth == 0 && (tag == HTML.Tag.BR || tag.breaksFlow())) text.append(' ');
                }
            }, true);
        } catch (IOException ignored) {
            return "";
        }
        return text.toString().replaceAll("(?U)\\s+", " ").strip();
    }

    // Only the toolbar supplied by the selected descriptor can opt into compact
    // rendering. Keep arbitrary plugin forms and custom toolbar widgets intact.
    private static boolean isSimpleButtonStrip(Component[] children) {
        boolean hasButton = false;
        for (Component child : children) {
            if (!child.isVisible() || child instanceof JSeparator || child instanceof Box.Filler) continue;
            if (!(child instanceof AbstractButton button)
                    || child instanceof com.intellij.ui.components.JBOptionButton
                    || button.getClientProperty(ServicesWindow.Row.class) != null) return false;
            hasButton = true;
        }
        return hasButton;
    }

    private void render(Component c, int depth) throws IOException {
        if (depth > 32) throw new IOException("Too many nested controls");
        if (c == null || !c.isVisible()) return;
        if (c instanceof com.intellij.uiDesigner.core.Spacer || c instanceof JScrollBar) return;
        renderedComponents.add(c);
        if (c instanceof JComponent component &&
            component.getClientProperty(ServicesWindow.Row.class) instanceof ServicesWindow.Row row) {
            String label = c instanceof JLabel text ? text.getText() : "";
            int flags = 0;
            if (c instanceof AbstractButton button) {
                if (serviceView != null && button instanceof JButton service) {
                    var navigation = serviceView.navigation(service, row);
                    if (navigation != null) afterServiceRefresh.put(controls.size(), navigation);
                }
                registerButton(button);
                label = button.getText();
                if (button.isSelected()) flags |= 1;
                if (Boolean.TRUE.equals(button.getClientProperty("expanded"))) flags |= 2;
            }
            write(8 + row.role().ordinal(), "" + (char)row.depth() + (char)flags + (label == null ? "" : label));
        } else if (c instanceof com.intellij.ui.SimpleColoredComponent colored) {
            write(1, colored.getCharSequence(false).toString());
        } else if (c instanceof SnapshotText snapshot) {
            renderReadOnlyText(snapshot.text.length(),
                    (start, length) -> snapshot.text.substring(start, start + length));
        } else if (c instanceof JLabel label) write(1, label.getText());
        else if (c instanceof JProgressBar bar) {
            progressBarWatches.computeIfAbsent(bar, ProgressBarWatch::new).visible = true;
            String value = bar.getString();
            if (bar.isIndeterminate() && (!bar.isStringPainted() || value == null || value.isBlank()))
                value = "Working…";
            write(1, value);
        }
        else if (c instanceof JPasswordField) {
            unsupported = true;
            write(7, "Password field");
        } else if (c instanceof JTextField field) textField(field);
        else if (c instanceof JTextArea text && !text.isEditable()) renderReadOnlyText(text);
        else if (c instanceof JEditorPane text && !text.isEditable() && "text/plain".equals(text.getContentType()))
            renderReadOnlyText(text);
        else if (c instanceof JEditorPane text && !text.isEditable()
                && text.getDocument() instanceof HTMLDocument document)
            renderHtml(text, document);
        else if (c instanceof JSeparator) write(3, "");
        else if (c instanceof AbstractButton button) {
            registerButton(button);
            int index = controls.size() - 1;
            if (renderingEditor != null
                    && button.getParent() instanceof com.intellij.openapi.actionSystem.SwingActionToolbar toolbar) {
                var projection = renderingEditor;
                var click = controls.get(index);
                afterServiceRefresh.put(index, mode -> {
                    if (mode == 0 && fileEditors == projection.manager()
                            && projection.manager().getTabComponent(projection.editor()) == projection.tab()
                            && visibleUnder(button, projection.tab()) && toolbar.retainsCommand(button)) {
                        click.accept(0);
                    }
                });
            } else if (serviceView != null) {
                var command = serviceView.retainedCommand(button, controls.get(index));
                if (command != null) afterServiceRefresh.put(index, command);
            }
            String label = buttonLabel(button);
            if (typedToggleControls && (button instanceof JCheckBox || button instanceof JRadioButton)) {
                writeTypedToggle(label, button.isEnabled(), button.isSelected(), button instanceof JRadioButton);
            } else if (typedToggleButtons && button instanceof JToggleButton) {
                int flags = (button.isEnabled() ? 1 : 0) | (button.isSelected() ? 2 : 0);
                write(26, (char)flags + label);
            } else {
                if (button instanceof JToggleButton) label = (button.isSelected() ? "☑ " : "☐ ") + label;
                write(button.isEnabled() ? 5 : 6, label);
            }
            if (button instanceof com.intellij.ui.components.JBOptionButton options && options.hasOptions()) {
                choice(options.areOptionsOpen() ? "Hide options" : "More options",
                       options.isEnabled(), options::toggleOptions);
                if (options.areOptionsOpen()) {
                    if (options.hasSeparator()) write(3, "");
                    for (var option : options.getOptionButtons()) render(option, depth + 1);
                }
            }
        } else if (c instanceof com.intellij.openapi.ui.Splitter split) {
            render(split.getFirstComponent(), depth + 1);
            render(split.getSecondComponent(), depth + 1);
        } else if (c instanceof JSplitPane split) {
            render(split.getLeftComponent(), depth + 1);
            render(split.getRightComponent(), depth + 1);
        } else if (c instanceof JScrollPane scroll) {
            var viewport = scroll.getViewport();
            if (viewport.getView() instanceof com.intellij.openapi.editor.impl.EditorComponentImpl
                    && scroll.getWidth() == 0 && scroll.getHeight() == 0) {
                // Detached editors have no Swing window to lay out their viewport.
                if (scroll instanceof com.intellij.openapi.editor.impl.EditorImpl.EditorScrollPane editorScroll) {
                    editorScroll.layoutDetachedViewport(640, 480);
                } else {
                    scroll.setSize(640, 480);
                    scroll.doLayout();
                    viewport.doLayout();
                }
            }
            render(viewport.getView(), depth + 1);
        }
        else if (c instanceof JComboBox<?> combo) renderComboBox(combo);
        else if (c instanceof JList<?> list) renderList(list);
        else if (c instanceof JTree tree) renderTree(tree);
        else if (c instanceof JTable table) renderTable(table);
        else if (c instanceof Box.Filler) return;
        else if (c instanceof JPanel || c instanceof Box || c instanceof JToolBar) {
            if (c instanceof com.intellij.openapi.actionSystem.ActionToolbar toolbar) toolbar.updateActionsImmediately();
            Component[] children = ((Container)c).getComponents();
            boolean scoped = structuredServiceToolbars && serviceView != null
                    && serviceView.isSelectionToolbar(c) && modal == null && settings == null
                    && confirmation == null && modalProgress == null && renderingEditor == null
                    && isSimpleButtonStrip(children);
            if (scoped) write(27, "");
            for (Component child : children) render(child, depth + 1);
            if (scoped) write(28, "");
        } else {
            renderedComponents.remove(c);
            unsupported = true;
            write(7, c.getClass().getSimpleName());
        }
    }

    private void snapshot() throws IOException {
        // Updating an action can run an event loop. A dialog or an input from that loop sends its own
        // frame, so the interrupted one starts again instead of mixing two sets of controls.
        while (!completeSnapshot()) {}
        frame.writeTo(response);
        response.flush();
        frame.reset();
    }

    private boolean completeSnapshot() throws IOException {
        long revision = ++frameRevision;
        frame.reset();
        var previous = renderedComponents;
        java.util.Set<Component> current = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
        renderedComponents = current;
        try {
            writeSnapshot();
            if (frameRevision != revision) return false;
            if (projected && visible && !isDisposed()) {
                if (renderedModal != null) uiProjection.showModal(current);
                else uiProjection.show(current);
            } else uiProjection.hide();
            projectionInputCurrent = projected;
            return true;
        } finally {
            renderedComponents = previous;
        }
    }

    private void writeSnapshot() throws IOException {
        renderedModal = null;
        renderedSettings = null;
        beforeRender.run();
        beforeSnapshot.run();
        com.intellij.openapi.application.ApplicationManager.reconcileWorkspaceSettings(project);
        if (manager.getContentCount() == 0) throw new IllegalStateException("No window content");
        controls.clear();
        afterServiceRefresh.clear();
        textFields.clear();
        rows = bytes = textViewBytes = projectedTableBytes = 0;
        editorTabIdentities.clear();
        projectedTables.clear();
        choiceWatches.values().forEach(watch -> watch.visible = false);
        tableWatches.values().forEach(watch -> watch.visible = false);
        progressBarWatches.values().forEach(watch -> watch.visible = false);
        try { renderWindow(); }
        finally {
            choiceWatches.values().removeIf(watch -> {
                if (watch.visible) return false;
                watch.close();
                return true;
            });
            tableWatches.values().removeIf(watch -> {
                if (watch.visible) return false;
                watch.close();
                return true;
            });
            progressBarWatches.values().removeIf(watch -> {
                if (watch.visible) return false;
                watch.close();
                return true;
            });
        }
        ServiceActionMenu frameMenu = null;
        if (settings == null && modal == null && confirmation == null && modalProgress == null) {
            renderProgress();
            renderNotifications();
            var services = serviceView;
            if (services != null) frameMenu = services.nativeMenu();
            if (frameMenu != null) writeBytes(19, frameMenu.encode());
        }
        if (externalUrl != null) {
            var url = externalUrl;
            externalUrl = null;
            if (modal == null && settings == null && confirmation == null && modalProgress == null)
                write(21, url);
        }
        String failure = backgroundError.get();
        if (failure != null) {
            cancelClipboard();
            cancelSettingsChoice();
            write(8 + ServicesWindow.Role.ERROR.ordinal(), "\0\0" + failure);
        } else if (modal != null || settings != null || confirmation != null || modalProgress != null) {
            cancelClipboard();
        }
        // A prompt is metadata for this exact settings draft, never an editor control index.
        var fileChoice = settingsChoice;
        if (fileChoice != null && projected && visible && fileChoice.session() == renderedSettings) {
            byte[] title = fileChoice.title().getBytes(StandardCharsets.UTF_8);
            byte[] offer = java.nio.ByteBuffer.allocate(Long.BYTES + title.length)
                    .putLong(fileChoice.token()).put(title).array();
            if (rows < FRAME_RECORD_LIMIT && offer.length <= FRAME_PAYLOAD_LIMIT - bytes)
                writeBytes(SETTINGS_CHOICE_RECORD, offer);
            else cancelSettingsChoice();
        }
        // Metadata spends only budget left by the complete legacy frame.
        for (var iterator = projectedTables.iterator(); iterator.hasNext();) {
            var table = iterator.next();
            if (rows < FRAME_RECORD_LIMIT && table.payload().length <= FRAME_PAYLOAD_LIMIT - bytes)
                writeBytes(TABLE_RECORD, table.payload());
            else iterator.remove();
        }
        if (clipboardCapture != null) {
            var text = clipboardCapture.take();
            if (text != null) {
                clipboardCapture = null;
                if (frameMenu == null && rows < FRAME_RECORD_LIMIT && text.length <= FRAME_PAYLOAD_LIMIT - bytes)
                    writeBytes(WindowClipboardCapture.RECORD, text);
            }
        }
        if (SERVICE_MENU_ICONS && frameMenu != null && rows < FRAME_RECORD_LIMIT) {
            var icons = frameMenu.encodeIcons();
            if (icons != null && icons.length <= FRAME_PAYLOAD_LIMIT - bytes)
                writeBytes(ServiceActionMenu.ICON_RECORD, icons);
        }
        int identityBytes = editorTabIdentities.size() * EDITOR_TAB_IDENTITY_BYTES;
        if (identityBytes > 0 && rows < FRAME_RECORD_LIMIT && identityBytes <= FRAME_PAYLOAD_LIMIT - bytes) {
            var identities = java.nio.ByteBuffer.allocate(identityBytes);
            for (var editor : editorTabIdentities) {
                identities.putShort((short) editor.ordinal()).putLong(editor.identity());
            }
            writeBytes(EDITOR_TAB_IDENTITIES_RECORD, identities.array());
        }
        out.writeByte(255);
        out.flush();
    }

    Runnable trackProgress(Project owner, TaskInfo task, ProgressIndicator indicator, Runnable onClose) {
        var item = new ActiveTask(task, indicator, onClose);
        if (owner != null && owner != project) return () -> {};
        boolean unavailable;
        synchronized (progress) {
            unavailable = closed || project.isDisposed();
            if (!unavailable) progress.add(item);
        }
        if (unavailable) {
            try { indicator.cancel(); }
            finally { onClose.run(); }
            return () -> {};
        }
        requestUpdate.run();
        return () -> {
            if (progress.remove(item)) requestUpdate.run();
        };
    }

    private void renderProgress() throws IOException {
        for (var item : progress.stream().limit(8).toList()) {
            if (STRUCTURED_PROGRESS) {
                if (!writeTaskProgress(item)) break;
                continue;
            }
            var task = item.task();
            var indicator = item.indicator();
            String summary = task.getTitle();
            if (indicator.isCanceled()) summary += " · Cancelling…";
            else if (!indicator.isIndeterminate()) summary += " · " + Math.round(100 * indicator.getFraction()) + "%";
            write(1, notificationText(summary));
            String text = java.util.Objects.toString(indicator.getText(), "");
            String detail = java.util.Objects.toString(indicator.getText2(), "");
            if (!text.isBlank()) write(1, notificationText(text));
            if (!detail.isBlank()) write(1, notificationText(detail));
            if (task.isCancellable() && !indicator.isCanceled()) {
                choice(notificationText(task.getCancelText() + " " + task.getTitle()), true, () -> {
                    if (progress.contains(item)) indicator.cancel();
                });
            }
        }
    }

    private boolean writeTaskProgress(ActiveTask item) throws IOException {
        var task = item.task();
        var indicator = item.indicator();
        boolean canceled = indicator.isCanceled();
        boolean determinate = !canceled && !indicator.isIndeterminate();
        int state = canceled ? 2 : determinate ? 1 : 0;
        int percent = determinate ? (int)Math.round(100 * Math.max(0, Math.min(1, indicator.getFraction()))) : 0;
        boolean cancellable = task.isCancellable() && !canceled;
        String cancelLabel = cancellable ? task.getCancelText() + " " + task.getTitle() : "";
        var payload = ("" + (char)state + (char)percent
                + progressText(task.getTitle()) + '\0' + progressText(indicator.getText())
                + '\0' + progressText(indicator.getText2()) + '\0' + progressText(cancelLabel))
                .getBytes(StandardCharsets.UTF_8);
        if (rows >= FRAME_RECORD_LIMIT || payload.length > FRAME_PAYLOAD_LIMIT - bytes) return false;
        writeBytes(TASK_PROGRESS_RECORD, payload);
        if (cancellable) registerChoice(true, () -> {
            if (!indicator.isCanceled() && progress.stream().anyMatch(active -> active == item))
                indicator.cancel();
        });
        return true;
    }

    private static String progressText(String text) {
        return notificationText(java.util.Objects.toString(text, "")).replace('\0', '\uFFFD');
    }

    void enqueueNotification(Project owner, Notification notification) {
        SwingUtilities.invokeLater(() -> {
            if (closed || project.isDisposed() || (owner != null && owner != project) || notification.isExpired()
                    || notifications.contains(notification)) return;
            if (notifications.size() == 5) notifications.removeFirst();
            notifications.addLast(notification);
            var view = new java.lang.ref.WeakReference<>(this);
            notification.whenExpired(() -> {
                var current = view.get();
                if (current != null) current.requestUpdate.run();
            });
            requestUpdate.run();
        });
    }

    private static String notificationText(String text) {
        return text.length() <= 2048 ? text : text.substring(0, 2048) + "…";
    }

    private boolean ownsNotification(Notification notification) {
        return !isDisposed() && !notification.isExpired() && !notification.isShowingPopupSuppressed()
                && notifications.stream().anyMatch(current -> current == notification);
    }

    private boolean ownsNotificationAction(Notification notification, int position, AnAction action) {
        if (!ownsNotification(notification)) return false;
        var actions = notification.getActions();
        return position < actions.size() && actions.get(position) == action;
    }

    private void notificationChoice(String label, boolean enabled, Runnable choose) throws IOException {
        int index = controls.size();
        choice(label, enabled, choose);
        if (enabled) afterServiceRefresh.put(index, mode -> {
            if (mode == 0) choose.run();
        });
    }

    private void renderNotifications() throws IOException {
        notifications.removeIf(item -> item.isExpired() || item.isShowingPopupSuppressed());
        for (var notification : notifications) {
            String title = notification.getTitle().isBlank() ? notification.getGroupId() : notification.getTitle();
            String severity = switch (notification.getType()) {
                case INFORMATION, IDE_UPDATE -> "";
                case WARNING -> "Warning: ";
                case ERROR -> "Error: ";
            };
            write(1, severity + notificationText(title));
            if (!notification.getSubtitle().isBlank()) write(1, notificationText(notification.getSubtitle()));
            write(1, notificationText(notification.getContent()));
            var actions = notification.getActions();
            int offset = notification.getCollapseDirection() == Notification.CollapseActionsDirection.KEEP_RIGHTMOST
                    ? Math.max(0, actions.size() - 8) : 0;
            for (int i = 0; i < Math.min(actions.size(), 8); i++) {
                int position = offset + i;
                var action = actions.get(position);
                com.intellij.openapi.actionSystem.DataContext context = key -> {
                    if (com.intellij.openapi.actionSystem.CommonDataKeys.PROJECT.is(key)) return project;
                    return Notification.KEY.is(key) ? notification : null;
                };
                var event = AnActionEvent.createFromAnAction(action, null, ActionPlaces.NOTIFICATION, context);
                action.update(event);
                String label = event.getPresentation().getText();
                if (label != null && !label.isBlank() && event.getPresentation().isVisible())
                    notificationChoice(notificationText(label), event.getPresentation().isEnabled(), () -> {
                        if (!ownsNotificationAction(notification, position, action)) return;
                        var current = AnActionEvent.createFromAnAction(action, null, ActionPlaces.NOTIFICATION, context);
                        action.update(current);
                        var presentation = current.getPresentation();
                        com.intellij.openapi.actionSystem.ex.ActionUtil.performAction(action, current,
                                () -> ownsNotificationAction(notification, position, action)
                                        && presentation.isEnabledAndVisible() && label.equals(presentation.getText()));
                    });
            }
            notificationChoice("Dismiss notification", true, () -> {
                if (ownsNotification(notification)) notification.expire();
            });
        }
    }

    private void renderWindow() throws IOException {
        if (settings != null && settings.isClosed()) settings = null;
        if (!visible || isDisposed()) write(0, id);
        else if (modal != null) renderModal();
        else if (modalProgress != null) {
            write(0, "Progress");
            renderProgress();
        }
        else if (confirmation != null) renderConfirmation();
        else if (settings != null) renderSettings();
        else {
            var contents = manager.getContents();
            for (int i = 0; i < contents.length; i++) {
                Content content = contents[i];
                write(0, content.getTabName());
                if (i == 0) {
                    if (titleActions != null) render(titleActions.getComponent(), 0);
                    if (gear != null) render(gear.getComponent(), 0);
                }
                render(content.getComponent(), 0);
            }
            if (fileEditors != null) {
                for (var editor : fileEditors.getAllEditors()) {
                    int ordinal = rows;
                    write(0, editor.getName());
                    if (editorTabIdentity) {
                        long identity = fileEditors.editorTabIdentity(editor);
                        if (identity > 0) editorTabIdentities.add(new EditorTabIdentity(ordinal, identity));
                    }
                    if (editorSelection) {
                        long revision = fileEditors.selectionRevision(editor);
                        if (revision > 0) write(22, Long.toString(revision));
                    }
                    for (var panel : com.intellij.ui.EditorNotifications.getInstance(project).getPanels(editor)) {
                        render(panel, 0);
                    }
                    var tab = fileEditors.getTabComponent(editor);
                    if (tab != null) {
                        renderingEditor = new EditorProjection(fileEditors, editor, tab);
                        try { render(tab, 0); }
                        finally { renderingEditor = null; }
                    }
                    choice("Close " + editor.getName(), true, () -> fileEditors.closeEditor(editor));
                }
            }
        }
    }

    void frame(int event, String factoryClass) {
        frame(event, factoryClass, null, null);
    }

    private void dispatchControl(int event, String text) {
        if (modal != null || renderedModal != null) {
            // Only the input namespace of the projected dialog is valid here.
            // Pending Services changes concern the background controls.
            if (modal == null || renderedModal != modal || modal.done) return;
            int index = event % 512;
            if (text != null) {
                if (setText(index, text)) modal.validation = null;
            } else if (event < 512) {
                controls.get(index).accept(0);
            }
            return;
        }
        boolean servicesChanged = invalidateControls.getAsBoolean();
        // A Services refresh does not replace the controls of the same open Settings session.
        boolean currentSettingsControls = renderedSettings != null && settings == renderedSettings
                && !settings.isClosed() && modal == null && confirmation == null && modalProgress == null;
        if (renderedSettings != null && !currentSettingsControls) return;

        boolean currentConfirmationControls = confirmation != null && confirmation == renderedConfirmation;
        int index = event % 512;
        if (servicesChanged && !currentSettingsControls && !currentConfirmationControls) {
            var survivor = afterServiceRefresh.get(index);
            if (survivor != null && text == null && modal == null && confirmation == null
                    && settings == null && modalProgress == null) survivor.accept(event / 512);
        } else if (text != null) {
            if (setText(index, text) && currentSettingsControls) validation = null;
        } else if (event < 2560 || (modal == null && confirmation == null && settings == null
                && modalProgress == null)) {
            controls.get(index).accept(event / 512);
        }
    }

    void frame(int event, String factoryClass, String text, Consumer<Throwable> response) {
        frame(event, factoryClass, text, response, 0, -1);
    }

    void frame(int event, String factoryClass, String text, Consumer<Throwable> response,
               long menuToken, int menuCommand) {
        if (reply != null) throw new IllegalStateException("A window response is already pending");
        reply = response;
        var previousHost = dialogHost;
        var previousClipboardDispatch = clipboardDispatch;
        externalUrl = null;
        if (event != -3) cancelClipboard();
        clipboardDispatch = response != null && projectionInputCurrent && event == WindowPool.INVOKE_SERVICE_MENU
                && menuCommand >= 0
                && modal == null && renderedModal == null && confirmation == null
                && settings == null && renderedSettings == null && modalProgress == null;
        try (var scope = ShowSettingsUtil.withWindowHost(this::openSettings)) {
            dialogHost = response != null
                    && (event >= 0 || event == WindowPool.INVOKE_SERVICE_MENU || event == WindowPool.TABLE_ACTION)
                    ? this : null;
            if (serviceView != null && event != WindowPool.INVOKE_SERVICE_MENU
                    && event != WindowPool.DISMISS_SERVICE_MENU) serviceView.closeNativeMenu();
            if (event == -1) {
                com.intellij.openapi.actionSystem.ActionManager.getInstance()
                    .attachWindowLoader(Thread.currentThread().getContextClassLoader());
                var owner = ToolWindowManager.getInstance(project);
                owner.attachWindow(this);
                windowOwner = owner;
                var factoryType = Class.forName(factoryClass, true, Thread.currentThread().getContextClassLoader())
                        .asSubclass(ToolWindowFactory.class);
                var factory = com.intellij.openapi.application.ApplicationManager.createExtension(factoryType, project);
                if (isDisposed()) throw new com.intellij.openapi.progress.ProcessCanceledException();
                factory.init(this);
                if (isDisposed()) throw new com.intellij.openapi.progress.ProcessCanceledException();
                factory.createToolWindowContent(project, this);
                if (isDisposed()) throw new com.intellij.openapi.progress.ProcessCanceledException();
                if (visible) publishShown();
                if (manager.getContentCount() == 0 && response != null) {
                    // Let content queued by the factory on the EDT populate the first reply.
                    var loader = Thread.currentThread().getContextClassLoader();
                    SwingUtilities.invokeLater(() -> finishDeferredInitialFrame(loader));
                    return;
                }
            } else if (event == WindowPool.INVOKE_SERVICE_MENU || event == WindowPool.DISMISS_SERVICE_MENU) {
                if (serviceView != null) {
                    if (!projectionInputCurrent || !visible || isDisposed() || modal != null || confirmation != null
                            || settings != null || modalProgress != null || invalidateControls.getAsBoolean()) {
                        serviceView.closeNativeMenu();
                    } else {
                        serviceView.finishNativeMenu(menuToken, event == WindowPool.INVOKE_SERVICE_MENU ? menuCommand : -1);
                    }
                }
            } else if (event == WindowPool.TABLE_ACTION) {
                if (structuredTables && projectionInputCurrent && visible && !isDisposed()
                        && modal == null && renderedModal == null && confirmation == null
                        && settings == null && renderedSettings == null && modalProgress == null
                        && !invalidateControls.getAsBoolean()) {
                    for (var table : projectedTables)
                        if (table.token() == menuToken) {
                            table.action().accept(menuCommand);
                            break;
                        }
                }
            } else if (event >= 0 && projectionInputCurrent && visible && !isDisposed()
                    && (confirmation == null || confirmation == renderedConfirmation)) {
                settingsChoiceDispatch = response != null && event < 512;
                try { dispatchControl(event, text); }
                finally { settingsChoiceDispatch = false; }
            }
            // The original action resumes after the nested frame returns to the EDT.
            // It sends the response after the action applies the user's decision.
            if (modal != null && modal.done) return;
            if (response == null || reply != null) snapshot();
            respond(null);
        } catch (Throwable failure) {
            cancelClipboard();
            cancelSettingsChoice();
            if (response == null) throw new IllegalStateException(failure);
            if (reply == null) reportBackgroundError.accept(failure);
            else respond(failure);
        } finally {
            dialogHost = previousHost;
            clipboardDispatch = previousClipboardDispatch;
        }
    }

    private void finishDeferredInitialFrame(ClassLoader loader) {
        var thread = Thread.currentThread();
        var previousLoader = thread.getContextClassLoader();
        thread.setContextClassLoader(loader);
        try (var scope = ShowSettingsUtil.withWindowHost(this::openSettings)) {
            if (isDisposed()) throw new com.intellij.openapi.progress.ProcessCanceledException();
            snapshot();
            respond(null);
        } catch (Throwable failure) {
            respond(failure);
        } finally {
            thread.setContextClassLoader(previousLoader);
        }
    }

    public static void main(String[] args) throws Exception {
        var out = new DataOutputStream(new BufferedOutputStream(System.out));
        System.setOut(System.err);
        var input = new DataInputStream(System.in);
        try {
            String project = Bridge.string(input);
            var host = new WindowHost(Bridge.string(input), () -> project, out);
            try {
                SwingUtilities.invokeAndWait(() -> host.frame(-1, args[0]));
                while (true) {
                    int index = input.readInt();
                    if (index < 0) break;
                    SwingUtilities.invokeAndWait(() -> host.frame(index, args[0]));
                }
            } finally {
                SwingUtilities.invokeAndWait(host::close);
            }
        } catch (EOFException closed) {
            // The editor closed the panel.
        } catch (Throwable failure) {
            for (int i=0; i<16 && failure.getCause()!=null; i++) failure=failure.getCause();
            byte[] data = failure.toString().getBytes(StandardCharsets.UTF_8);
            out.writeByte(4);
            out.writeInt(Math.min(data.length,4096));
            out.write(data,0,Math.min(data.length,4096));
            out.flush();
        }
        System.exit(0);
    }
}
