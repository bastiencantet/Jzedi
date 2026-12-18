package com.intellij.openapi.ui;

import com.intellij.openapi.Disposable;
import com.intellij.openapi.actionSystem.CommonDataKeys;
import com.intellij.ide.DataManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.AsyncResult;
import com.intellij.openapi.util.Computable;
import com.intellij.openapi.util.Disposer;
import com.intellij.openapi.util.Key;
import java.awt.AWTEvent;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Container;
import java.awt.Dialog.ModalityType;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.KeyboardFocusManager;
import java.awt.Point;
import java.awt.Window;
import java.awt.event.ActionEvent;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import javax.swing.AbstractAction;
import javax.swing.Action;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.JRootPane;
import javax.swing.SwingUtilities;
import potpourri.Bridge;

public abstract class DialogWrapper {
    public static final String IS_VISUAL_PADDING_COMPENSATED_ON_COMPONENT_LEVEL_KEY = "isVisualPaddingCompensatedOnComponentLevel";
    public static final Key<Boolean> KEEP_POPUPS_OPEN = Key.create("bridge.dialog.keepPopups");
    public static final int OK_EXIT_CODE = 0;
    public static final int CANCEL_EXIT_CODE = 1;
    public static final int CLOSE_EXIT_CODE = 1;
    public static final int NEXT_USER_EXIT_CODE = 2;
    public static final String DEFAULT_ACTION = "DefaultAction";
    public static final String FOCUSED_ACTION = "FocusedAction";
    public static final String MAC_ACTION_ORDER = "MacActionOrder";
    public static final int DEFAULT_ACTION_ORDER = 100;
    public static final Object DIALOG_CONTENT_PANEL_PROPERTY = new Object();
    private static final Object OWNER_KEY = new Object();

    public enum IdeModalityType {
        IDE, PROJECT, MODELESS;

        public ModalityType toAwtModality() {
            return switch (this) {
                case IDE -> ModalityType.APPLICATION_MODAL;
                case PROJECT -> ModalityType.DOCUMENT_MODAL;
                case MODELESS -> ModalityType.MODELESS;
            };
        }
    }

    public enum DialogStyle { NO_STYLE, COMPACT }
    public interface DoNotAskOption extends com.intellij.openapi.ui.DoNotAskOption {}

    protected final Disposable myDisposable = Disposer.newDisposable("Dialog");
    protected Action myOKAction = new OkAction();
    protected Action myCancelAction = new DialogWrapperAction("Cancel") {
        @Override protected void doAction(ActionEvent event) { doCancelAction(event); }
    };
    protected Action myHelpAction = new DialogWrapperAction("Help") {
        @Override protected void doAction(ActionEvent event) { doHelpAction(); }
    };
    protected boolean myPerformAction;
    protected JCheckBox myCheckBoxDoNotShowDialog;
    protected JComponent myPreferredFocusedComponent;

    private final Map<Action, JButton> buttons = new IdentityHashMap<>();
    private final Project project;
    private final Component parent;
    private final JRootPane root = new JRootPane();
    private final JPanel content = new JPanel(new BorderLayout());
    private JComponent center;
    private String title = "Plugin";
    private IdeModalityType modality;
    private int exitCode = CANCEL_EXIT_CODE;
    private boolean initialized;
    private boolean visible;
    private boolean closed;
    private boolean disposed;
    private boolean resizable = true;
    private boolean crossCloses = true;
    private boolean keepPopupsOpen;
    private String error;
    private Point location = new Point();
    private Computable<? extends Point> initialLocation;
    private com.intellij.openapi.ui.DoNotAskOption doNotAsk;

    protected DialogWrapper(Project project) { this(project, true); }
    protected DialogWrapper(Project project, boolean canBeParent) { this(project, canBeParent, IdeModalityType.IDE); }
    protected DialogWrapper(Project project, boolean canBeParent, IdeModalityType modality) {
        this(project, null, canBeParent, modality);
    }
    protected DialogWrapper(boolean canBeParent) { this((Project)null, canBeParent); }
    protected DialogWrapper(boolean canBeParent, boolean applicationModalIfPossible) {
        this(null, canBeParent, applicationModalIfPossible);
    }
    protected DialogWrapper(Project project, boolean canBeParent, boolean applicationModalIfPossible) {
        this(project, canBeParent, applicationModalIfPossible ? IdeModalityType.IDE : IdeModalityType.PROJECT);
    }
    protected DialogWrapper(Component parent, boolean canBeParent) {
        this(parent == null ? null : CommonDataKeys.PROJECT.getData(DataManager.getInstance().getDataContext(parent)),
                parent, canBeParent, IdeModalityType.IDE);
    }
    protected DialogWrapper(Project project, Component parent, boolean canBeParent, IdeModalityType modality) {
        this.project = project;
        this.parent = parent;
        this.modality = Objects.requireNonNull(modality);
        content.putClientProperty(OWNER_KEY, this);
        content.putClientProperty(DIALOG_CONTENT_PANEL_PROPERTY, Boolean.TRUE);
        root.setContentPane(content);
    }
    protected DialogWrapper(Project project, Component parent, boolean canBeParent, IdeModalityType modality, boolean createSouth) {
        this(project, parent, canBeParent, modality);
        includeSouth = createSouth;
    }
    protected DialogWrapper(Project project, Component parent, boolean canBeParent, IdeModalityType modality,
            boolean createSouth, boolean loadFromDefaultLocation) {
        this(project, parent, canBeParent, modality, createSouth);
    }

    private boolean includeSouth = true;

    public final Project bridgeOwnerProject() { return project; }
    protected abstract JComponent createCenterPanel();
    protected JComponent createNorthPanel() { return null; }
    protected DialogStyle getStyle() { return DialogStyle.NO_STYLE; }
    protected void init() {
        if (initialized) return;
        if (disposed) throw new IllegalStateException("Dialog is closed");
        var north = createNorthPanel();
        center = createCenterPanel();
        if (north != null) content.add(north, BorderLayout.NORTH);
        if (center != null) content.add(center, BorderLayout.CENTER);
        if (includeSouth) {
            var south = createSouthPanel();
            if (south != null) content.add(south, BorderLayout.SOUTH);
        }
        initialized = true;
    }

    protected Action[] createActions() { return new Action[]{myOKAction, myCancelAction}; }
    protected Action[] createLeftSideActions() { return new Action[0]; }
    protected Action getOKAction() { return myOKAction; }
    protected Action getCancelAction() { return myCancelAction; }
    protected Action getHelpAction() { return myHelpAction; }
    protected void doHelpAction() {}
    protected JComponent createSouthPanel() {
        var row = new JPanel(new BorderLayout());
        var left = new ArrayList<JButton>();
        for (var action : createLeftSideActions()) left.add(createJButtonForAction(action));
        var right = new ArrayList<JButton>();
        for (var action : createActions()) right.add(createJButtonForAction(action));
        row.add(layoutButtonsPanel(left), BorderLayout.WEST);
        row.add(layoutButtonsPanel(right), BorderLayout.EAST);
        var checkbox = createDoNotAskCheckbox();
        if (checkbox != null) row.add(checkbox, BorderLayout.CENTER);
        return row;
    }
    public static JPanel layoutButtonsPanel(List<? extends JButton> buttons) {
        var panel = new JPanel(new FlowLayout(FlowLayout.TRAILING));
        buttons.forEach(panel::add);
        return panel;
    }
    protected JButton createJButtonForAction(Action action) {
        var button = createJButtonForAction(action, root);
        buttons.put(action, button);
        return button;
    }
    public static JButton createJButtonForAction(Action action, JRootPane pane) {
        var button = new JButton(action);
        if (pane != null && Boolean.TRUE.equals(action.getValue(DEFAULT_ACTION))) pane.setDefaultButton(button);
        return button;
    }
    protected JButton getButton(Action action) { return buttons.get(action); }
    protected Map<Action, JButton> getButtonMap() { return Map.copyOf(buttons); }

    protected ValidationInfo doValidate() { return null; }
    protected List<ValidationInfo> doValidateAll() {
        var validation = doValidate();
        return validation == null ? List.of() : List.of(validation);
    }
    public final List<ValidationInfo> performValidateAll() { return List.copyOf(doValidateAll()); }
    protected final void setErrorInfoAll(List<ValidationInfo> errors) { updateErrorInfo(errors); }
    protected void updateErrorInfo(List<ValidationInfo> errors) {
        error = errors.isEmpty() ? null : errors.get(0).message;
    }
    protected void setErrorText(String text) { setErrorText(text, null); }
    protected void setErrorText(String text, JComponent component) { error = text; }
    public final String bridgeErrorText() { return error; }
    protected void applyFields() {
        if (center instanceof DialogPanel panel) panel.apply();
    }

    private boolean begin() {
        if (closed || disposed) throw new IllegalStateException("Dialog is closed");
        if (visible) throw new IllegalStateException("Dialog is already visible");
        if (!initialized) init();
        if (project != null && project.isDisposed()) { close(CANCEL_EXIT_CODE); return false; }
        beforeShowCallback();
        if (closed) return false;
        visible = true;
        return true;
    }
    public void beforeShowCallback() {}
    protected boolean toBeShown() {
        return myCheckBoxDoNotShowDialog == null || !myCheckBoxDoNotShowDialog.isSelected();
    }

    public boolean showAndGet() {
        if (!isModal()) throw new IllegalStateException("showAndGet requires a modal dialog");
        if (!begin()) return isOK();
        try {
            if (!Bridge.confirm(this, center, this::accept) && !closed) cancelFromHost();
            return isOK();
        } finally {
            if (!closed) disposeIfNeeded();
        }
    }
    public AsyncResult<Boolean> showAndGetOk() { return AsyncResult.done(showAndGet()); }
    public void show() {
        if (!begin()) return;
        try { Bridge.show(this, center, this::accept, this::cancelFromHost); }
        catch (RuntimeException | Error failure) {
            disposeIfNeeded();
            throw failure;
        }
    }

    private boolean accept() { performOKAction(); return isOK(); }
    public final void performOKAction() {
        if (closed || disposed || myPerformAction || !isOKActionEnabled()) return;
        myPerformAction = true;
        try { doOKAction(); }
        finally { myPerformAction = false; }
    }
    public void clickDefaultButton() { performOKAction(); }
    protected void doOKAction() {
        if (closed || disposed || !isOKActionEnabled()) return;
        var errors = performValidateAll();
        updateErrorInfo(errors);
        if (errors.stream().anyMatch(DialogPanel::blocks)) return;
        if (center instanceof DialogPanel panel) {
            try { panel.validateInput(); }
            catch (DialogPanel.InvalidInput failure) { setErrorText(failure.getMessage()); return; }
        }
        applyFields();
        close(OK_EXIT_CODE, true, ExitActionType.OK);
    }

    private void cancelFromHost() {
        doCancelAction();
        if (!closed) disposeIfNeeded();
    }
    public void doCancelAction() { close(CANCEL_EXIT_CODE, true, ExitActionType.CANCEL); }
    public void doCancelAction(AWTEvent source) { doCancelAction(); }
    public final void close(int code) { close(code, true); }
    public final void close(int code, ExitActionType type) { close(code, true, type); }
    public final void close(int code, boolean recordChoice) { close(code, recordChoice, ExitActionType.UNDEFINED); }
    public final void close(int code, boolean recordChoice, ExitActionType type) {
        Objects.requireNonNull(type);
        if (closed || disposed) return;
        exitCode = code;
        closed = true;
        visible = false;
        try {
            if (recordChoice && doNotAsk != null && myCheckBoxDoNotShowDialog != null
                    && (code == OK_EXIT_CODE || doNotAsk.shouldSaveOptionsOnCancel()))
                doNotAsk.setToBeShown(toBeShown(), code);
        } finally {
            disposeIfNeeded();
        }
    }
    public int getExitCode() { return exitCode; }
    public boolean isOK() { return closed && exitCode == OK_EXIT_CODE; }
    public boolean isVisible() { return visible && !disposed; }
    public boolean isShowing() { return isVisible(); }
    public boolean isDisposed() { return disposed; }
    public final Disposable getDisposable() { return myDisposable; }

    public void disposeIfNeeded() {
        if (disposed) return;
        try { dispose(); }
        finally { finishDisposal(); }
    }
    protected void dispose() { finishDisposal(); }

    private void finishDisposal() {
        if (disposed) return;
        disposed = true;
        closed = true;
        visible = false;
        try { Disposer.dispose(myDisposable); }
        finally {
            content.putClientProperty(OWNER_KEY, null);
            if (SwingUtilities.isEventDispatchThread()) Bridge.closeDialog(this, isOK());
        }
    }

    public void setDoNotAskOption(com.intellij.openapi.ui.DoNotAskOption option) { doNotAsk = option; }
    public void setDoNotAskOption(DoNotAskOption option) { setDoNotAskOption((com.intellij.openapi.ui.DoNotAskOption)option); }
    protected JComponent createDoNotAskCheckbox() {
        if (doNotAsk == null || !doNotAsk.canBeHidden()) return null;
        myCheckBoxDoNotShowDialog = new JCheckBox(doNotAsk.getDoNotShowMessage(), !doNotAsk.isToBeShown());
        return myCheckBoxDoNotShowDialog;
    }
    protected String getDoNotShowMessage() { return doNotAsk == null ? null : doNotAsk.getDoNotShowMessage(); }

    public void pack() { root.setSize(root.getPreferredSize()); root.revalidate(); root.repaint(); }
    public void setTitle(String title) { this.title = Objects.requireNonNull(title); }
    public String getTitle() { return title; }
    public void setOKButtonText(String text) { myOKAction.putValue(Action.NAME, Objects.requireNonNull(text)); }
    public void setCancelButtonText(String text) { myCancelAction.putValue(Action.NAME, Objects.requireNonNull(text)); }
    public String getOKButtonText() { return Objects.toString(myOKAction.getValue(Action.NAME), "OK"); }
    public String getCancelButtonText() { return Objects.toString(myCancelAction.getValue(Action.NAME), "Cancel"); }
    public boolean bridgeShowCancelButton() { return true; }
    public void setModal(boolean value) { modality = value ? IdeModalityType.IDE : IdeModalityType.MODELESS; }
    public boolean isModal() { return modality != IdeModalityType.MODELESS; }
    public boolean isOKActionEnabled() { return myOKAction.isEnabled(); }
    public void setOKActionEnabled(boolean enabled) { myOKAction.setEnabled(enabled); }
    protected final void setOKButtonIcon(javax.swing.Icon icon) { myOKAction.putValue(Action.SMALL_ICON, icon); }
    protected final void setOKButtonMnemonic(int key) { myOKAction.putValue(Action.MNEMONIC_KEY, key); }
    protected final void setOKButtonTooltip(String text) { myOKAction.putValue(Action.SHORT_DESCRIPTION, text); }
    public final void setCrossClosesWindow(boolean value) { crossCloses = value; }
    public boolean shouldCloseOnCross() { return crossCloses; }
    public boolean isKeepPopupsOpen() { return keepPopupsOpen; }
    public void setKeepPopupsOpen(boolean value) { keepPopupsOpen = value; }
    public boolean isResizable() { return resizable; }
    public void setResizable(boolean value) { resizable = value; }
    public JRootPane getRootPane() { return root; }
    public Container getContentPane() { return content; }
    public JComponent getContentPanel() { return content; }
    public JComponent getPreferredFocusedComponent() { return myPreferredFocusedComponent; }
    public Dimension getSize() { return root.getSize(); }
    public Dimension getPreferredSize() { return root.getPreferredSize(); }
    public void setSize(int width, int height) { root.setSize(width, height); }
    public Point getLocation() { return new Point(location); }
    public void setLocation(Point position) { location = new Point(position); }
    public void setLocation(int x, int y) { setLocation(new Point(x, y)); }
    public Window getOwner() { return parent instanceof Window window ? window : parent == null ? null : SwingUtilities.getWindowAncestor(parent); }
    public Window getWindow() { return SwingUtilities.getWindowAncestor(root); }
    public Point getInitialLocation() { return initialLocation == null ? null : initialLocation.compute(); }
    public void setInitialLocationCallback(Computable<? extends Point> callback) { initialLocation = callback; }
    protected String getDimensionServiceKey() { return null; }
    public final String getDimensionKey() { return getDimensionServiceKey(); }

    public static DialogWrapper findInstance(Component component) {
        for (var current = component; current != null; current = current.getParent()) {
            if (current instanceof JComponent value && value.getClientProperty(OWNER_KEY) instanceof DialogWrapper owner
                    && !owner.isDisposed()) return owner;
        }
        return null;
    }
    public static DialogWrapper findInstanceFromFocus() { return findInstance(KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner()); }

    public abstract class DialogWrapperAction extends AbstractAction {
        protected DialogWrapperAction(String name) { super(name); }
        @Override public void actionPerformed(ActionEvent event) {
            if (isEnabled() && !DialogWrapper.this.isDisposed()) doAction(event);
        }
        protected abstract void doAction(ActionEvent event);
    }
    public class DialogWrapperExitAction extends DialogWrapperAction {
        protected final int myExitCode;
        public DialogWrapperExitAction(String name, int exitCode) { super(name); myExitCode = exitCode; }
        @Override protected void doAction(ActionEvent event) { close(myExitCode); }
    }
    public class OkAction extends DialogWrapperAction {
        protected OkAction() { super("OK"); putValue(DEFAULT_ACTION, true); }
        @Override protected void doAction(ActionEvent event) { performOKAction(); }
    }
}
