package com.intellij.ui.popup;

import com.intellij.openapi.Disposable;
import com.intellij.openapi.actionSystem.DataContext;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.DialogWrapper;
import com.intellij.openapi.ui.popup.ActiveIcon;
import com.intellij.openapi.ui.popup.IconButton;
import com.intellij.openapi.ui.popup.JBPopup;
import com.intellij.openapi.ui.popup.JBPopupFactory;
import com.intellij.openapi.ui.popup.JBPopupListener;
import com.intellij.openapi.ui.popup.LightweightWindowEvent;
import com.intellij.openapi.ui.popup.MouseChecker;
import com.intellij.openapi.util.Computable;
import com.intellij.openapi.util.Condition;
import com.intellij.openapi.util.Disposer;
import com.intellij.openapi.util.Pair;
import com.intellij.ui.awt.RelativePoint;
import com.intellij.util.Processor;
import java.awt.AWTEvent;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.GraphicsEnvironment;
import java.awt.KeyboardFocusManager;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.Toolkit;
import java.awt.Window;
import java.awt.event.AWTEventListener;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.WindowEvent;
import java.lang.reflect.InvocationTargetException;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import javax.swing.AbstractAction;
import javax.swing.BorderFactory;
import javax.swing.Icon;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JLayeredPane;
import javax.swing.JPanel;
import javax.swing.KeyStroke;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import potpourri.Bridge;
import potpourri.WindowPool;

/** A worker-owned Swing popup. Native workers use the existing dialog projection. */
public class SwingPopup implements JBPopup {
    static final class Options {
        Project project;
        String title;
        boolean resizable;
        boolean movable;
        boolean requestFocus = true;
        boolean focusable = true;
        boolean cancelOutside = true;
        boolean cancelOnOtherWindow;
        boolean cancelOnDeactivation = true;
        boolean escape = true;
        boolean locateByContent;
        boolean fitScreen = true;
        boolean stretchWidth;
        boolean stretchHeight;
        boolean border = true;
        boolean shadow = true;
        boolean modalContext;
        boolean mayBeParent;
        float alpha = 1;
        Dimension minimum = new Dimension();
        Color borderColor;
        IconButton cancelButton;
        ActiveIcon titleIcon;
        Component[] focusOwners = new Component[0];
        Component settings;
        JComponent advertiser;
        String adText;
        int adAlignment = SwingConstants.LEADING;
        String dimensionKey;
        boolean storeLocation;
        Computable<Boolean> cancelCallback;
        Condition<? super Project> focusCondition;
        MouseChecker mouseOut;
        Processor<? super JBPopup> pin;
        Runnable okHandler;
        final List<JBPopupListener> listeners = new ArrayList<>();
        final List<Object> userData = new ArrayList<>();
        final List<Pair<ActionListener, KeyStroke>> shortcuts = new ArrayList<>();
    }

    private static final class Lifetime implements Disposable {
        private final List<SwingPopup> popups = new ArrayList<>();
        private final Map<Project, Map<String, Rectangle>> bounds = new IdentityHashMap<>();
        private boolean retired;

        synchronized void add(SwingPopup popup) {
            if (retired) throw new IllegalStateException("The popup worker has closed");
            popups.add(popup);
        }
        synchronized void remove(SwingPopup popup) { popups.remove(popup); }
        synchronized List<SwingPopup> visiblePopups() { return popups.stream().filter(SwingPopup::isVisible).toList(); }
        synchronized Rectangle bounds(Project project, String key) {
            var byKey = bounds.get(project);
            var previous = byKey == null ? null : byKey.get(key);
            return previous == null ? null : new Rectangle(previous);
        }
        synchronized void store(Project project, String key, Rectangle value) {
            if (retired) return;
            var byKey = bounds.computeIfAbsent(project, ignored -> new java.util.LinkedHashMap<>());
            if (byKey.size() >= 128 && !byKey.containsKey(key)) byKey.remove(byKey.keySet().iterator().next());
            byKey.put(key, new Rectangle(value));
        }
        @Override public void dispose() {
            List<SwingPopup> closing;
            synchronized (this) {
                retired = true;
                closing = List.copyOf(popups);
                popups.clear();
                bounds.clear();
            }
            for (var popup : closing) popup.releaseFromWorker();
        }
    }

    private final Lifetime lifetime;
    private final ClassLoader loader;
    private final Options options;
    private final JPanel surface = new JPanel(new BorderLayout());
    private final JPanel header = new JPanel(new BorderLayout(6, 0));
    private final JLabel caption = new JLabel();
    private final JLabel ad = new JLabel();
    private final List<JBPopupListener> listeners = new ArrayList<>();
    private final List<Runnable> cleanup = new ArrayList<>();
    private final java.util.Map<KeyStroke, ActionListener> shortcuts = new java.util.LinkedHashMap<>();
    private JComponent preferredFocus;
    private JComponent body;
    private List<Object> userData;
    private Dimension requestedSize;
    private Point requestedLocation;
    private Point placement;
    private Runnable finalRunnable;
    private Runnable deferredClosed;
    private java.util.function.BooleanSupplier selectionAvailable = () -> true;
    private Runnable select = () -> {};
    private boolean enterEnabled = true;
    private boolean insideProjectedAccept;
    private Runnable disconnect;
    private JDialog window;
    private JLayeredPane layer;
    private DialogWrapper projected;
    private AWTEventListener outsideEvents;
    private Component invoker;
    private boolean shown;
    private boolean closing;
    private boolean projectingDialog;
    private volatile boolean disposed;
    private volatile boolean visible;
    private volatile boolean retired;

    protected SwingPopup() { this(null, null, new Options()); }

    protected SwingPopup(Project project) { this(null, null, withProject(project)); }

    private static Options withProject(Project project) {
        var options = new Options();
        options.project = project;
        return options;
    }

    SwingPopup(JComponent content, JComponent preferredFocus, Options options) {
        this.options = options;
        this.preferredFocus = preferredFocus;
        loader = WindowPool.pluginCallerLoader();
        var workerProject = WindowPool.currentWindowProject();
        if (workerProject != null && options.project != null && options.project != workerProject)
            throw new IllegalArgumentException("The popup belongs to a different project");
        if (options.project == null) options.project = workerProject;
        if (options.project != null && options.project.isDisposed()) throw new IllegalStateException("The popup project is closed");
        lifetime = ApplicationManager.getApplication().getService(Lifetime.class);
        listeners.addAll(options.listeners);
        userData = List.copyOf(options.userData);
        finalRunnable = options.okHandler;
        for (var shortcut : options.shortcuts) shortcuts.put(shortcut.second, shortcut.first);
        surface.putClientProperty(JBPopup.KEY, this);
        surface.add(header, BorderLayout.NORTH);
        header.add(caption, BorderLayout.CENTER);
        caption.setText(options.title);
        caption.setIcon(options.titleIcon);
        header.setVisible(options.title != null || options.settings != null || options.cancelButton != null || options.pin != null);
        addHeaderControls();
        updateBorder();
        if (options.advertiser != null) surface.add(options.advertiser, BorderLayout.SOUTH);
        else if (options.adText != null) installAd(options.adText, options.adAlignment);
        if (content != null) installContent(content, preferredFocus);
        lifetime.add(this);
        if (options.project != null) {
            try { disconnect = Disposer.registerWithDisposal(options.project, () -> { if (!disposed) releaseFromWorker(); }); }
            catch (RuntimeException failure) { lifetime.remove(this); throw failure; }
        }
    }

    private void addHeaderControls() {
        var controls = new JPanel();
        if (options.settings != null) controls.add(options.settings);
        if (options.pin != null) {
            var pin = new JButton("Pin");
            pin.addActionListener(event -> runOnEdt(() -> { if (!disposed && options.pin.process(this)) finish(false, false); }));
            controls.add(pin);
        }
        if (options.cancelButton != null) {
            var button = new JButton(options.cancelButton.getRegular());
            button.setRolloverIcon(options.cancelButton.getHovered());
            button.setToolTipText(options.cancelButton.getTooltip());
            button.addActionListener(event -> cancel());
            controls.add(button);
        }
        if (controls.getComponentCount() != 0) header.add(controls, BorderLayout.EAST);
    }

    protected final void installContent(JComponent content, JComponent focus) {
        if (body != null) surface.remove(body);
        body = Objects.requireNonNull(content);
        preferredFocus = focus;
        surface.add(body, BorderLayout.CENTER);
        surface.revalidate();
    }

    public final void onCleanup(Runnable action) { cleanup.add(action); }
    public final void setSelectionHandler(java.util.function.BooleanSupplier available, Runnable selection, boolean enter) {
        selectionAvailable = Objects.requireNonNull(available);
        select = Objects.requireNonNull(selection);
        enterEnabled = enter;
    }
    protected final Project popupProject() { return options.project; }
    protected final boolean isWorkerRetired() { return retired; }
    protected final boolean isProjectingDialog() { return projectingDialog; }

    @Override public void show(RelativePoint anchor) { runOnEdt(() -> showOnEdt(anchor, false)); }
    @Override public void showInScreenCoordinates(Component owner, Point point) {
        Objects.requireNonNull(point);
        runOnEdt(() -> { invoker = owner; showOnEdt(new RelativePoint(point), false); });
    }
    @Override public void showInCenterOf(Component component) {
        runOnEdt(() -> showOnEdt(new RelativePoint(component, new Point(component.getWidth() / 2, component.getHeight() / 2)), true));
    }
    @Override public void showCenteredInCurrentWindow(Project project) {
        if (project != null && options.project != null && options.project != project)
            throw new IllegalArgumentException("The popup belongs to a different project");
        showInFocusCenter();
    }

    protected boolean beforeShow() { return true; }
    protected boolean canAccept() { return selectionAvailable.getAsBoolean(); }
    protected boolean accept(InputEvent input) { select.run(); return true; }
    protected void canceled() {}

    private void showOnEdt(RelativePoint anchor, boolean centered) {
        if (!canShow() || WindowPool.isWindowDisposed(loader) || options.project != null && options.project.isDisposed())
            throw new IllegalStateException("The popup cannot be shown in this worker");
        if (anchor == null) {
            var focus = KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner();
            if (focus != null && focus.isShowing()) {
                var root = SwingUtilities.getRootPane(focus);
                var component = root == null ? focus : root;
                anchor = new RelativePoint(component, new Point(component.getWidth() / 2, component.getHeight() / 2));
                centered = true;
            }
        }
        if (anchor != null && anchor.getComponent() != null) invoker = anchor.getComponent();
        var root = invoker == null ? null : SwingUtilities.getRootPane(invoker);
        boolean desktop = !GraphicsEnvironment.isHeadless() && invoker != null && invoker.isShowing();
        boolean hosted = !desktop && (Bridge.canConfirmSynchronously() || WindowPool.currentWindowProject() != null);
        if (!desktop && !hosted && root == null && !(invoker instanceof JLayeredPane))
            throw new IllegalStateException("No Swing or worker surface is available for this popup");
        if (!beforeShow() || disposed) return;
        installShortcuts();
        shown = true;
        try {
            var event = new LightweightWindowEvent(this);
            for (var listener : List.copyOf(listeners)) listener.beforeShown(event);
            if (disposed) return;
            if (hosted) {
                showProjected();
            } else if (desktop) {
                showWindow(anchor, centered);
            } else {
                showInLayer(invoker instanceof JLayeredPane pane ? pane : root.getLayeredPane(), anchor, centered);
            }
        } catch (RuntimeException | Error failure) {
            try { finish(false, false); }
            catch (RuntimeException | Error cleanupFailure) {
                if (cleanupFailure != failure) failure.addSuppressed(cleanupFailure);
            }
            throw failure;
        }
    }

    private void installShortcuts() {
        if (enterEnabled) installShortcut(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0), event -> closeOk(null));
        if (options.escape) installShortcut(KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), event -> cancel());
        shortcuts.forEach(this::installShortcut);
    }

    private void installShortcut(KeyStroke stroke, ActionListener action) {
        var key = new Object();
        surface.getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT).put(stroke, key);
        surface.getActionMap().put(key, new AbstractAction() {
            @Override public void actionPerformed(ActionEvent event) { runOnEdt(() -> { if (!disposed) action.actionPerformed(event); }); }
        });
    }

    public final void registerShortcut(KeyStroke key, ActionListener operation) {
        if (shown) throw new IllegalStateException("Popup shortcuts must be installed before show");
        shortcuts.put(Objects.requireNonNull(key), Objects.requireNonNull(operation));
    }

    private void showProjected() {
        projectingDialog = true;
        projected = new DialogWrapper(options.project) {
            { setTitle(options.title == null ? "Popup" : options.title); setOKButtonText("Select"); init(); }
            @Override protected JComponent createCenterPanel() { return surface; }
            @Override public boolean isOKActionEnabled() { return !disposed && canAccept(); }
            @Override protected void doOKAction() {
                runOnEdt(() -> {
                    if (!disposed && canAccept() && accept(null)) {
                        super.doOKAction();
                        insideProjectedAccept = true;
                        try { finish(true, false); }
                        finally { insideProjectedAccept = false; }
                    }
                });
            }
        };
        visible = true;
        try { projected.show(); }
        finally {
            projected = null;
            projectingDialog = false;
            if (!disposed) finish(false, false);
            else if (deferredClosed != null) {
                var callback = deferredClosed;
                deferredClosed = null;
                callback.run();
            }
        }
    }

    private void showWindow(RelativePoint anchor, boolean centered) {
        Window owner = SwingUtilities.getWindowAncestor(invoker);
        if (owner instanceof JDialog parent
                && parent.getContentPane() instanceof JComponent ancestor
                && ancestor.getClientProperty(JBPopup.KEY) instanceof SwingPopup popup
                && !popup.options.mayBeParent) owner = parent.getOwner();
        window = new JDialog(owner);
        window.setDefaultCloseOperation(JDialog.DO_NOTHING_ON_CLOSE);
        window.setUndecorated(true);
        window.setContentPane(surface);
        window.setFocusableWindowState(options.focusable);
        window.setAutoRequestFocus(wantsFocus());
        window.setMinimumSize(options.minimum);
        if (options.alpha != 1 && window.getGraphicsConfiguration().getDevice()
                .isWindowTranslucencySupported(java.awt.GraphicsDevice.WindowTranslucency.TRANSLUCENT)) window.setOpacity(options.alpha);
        var size = initialSize();
        window.setSize(size);
        var location = initialLocation(anchor.getScreenPoint(), size, centered);
        if (options.fitScreen) location = fit(location, size, window.getGraphicsConfiguration().getBounds());
        window.setLocation(location);
        placement = window.getLocation();
        if (options.movable) installMoveHandler();
        if (options.resizable) installResizeHandler();
        installOutsideEvents();
        visible = true;
        window.setVisible(true);
        requestPopupFocus();
    }

    private void showInLayer(JLayeredPane pane, RelativePoint anchor, boolean centered) {
        layer = pane;
        var origin = anchor == null ? new Point() : anchor.getPointOn(layer).getPoint();
        var size = initialSize();
        var location = initialLocation(origin, size, centered);
        if (options.fitScreen) location = fit(location, size, new Rectangle(layer.getSize()));
        placement = new Point(location);
        surface.setBounds(new Rectangle(location, size));
        layer.add(surface, JLayeredPane.POPUP_LAYER);
        layer.revalidate();
        layer.repaint();
        if (options.movable) installMoveHandler();
        if (options.resizable) installResizeHandler();
        installOutsideEvents();
        visible = true;
        requestPopupFocus();
    }

    private boolean wantsFocus() {
        return options.focusable && options.requestFocus
                && (options.focusCondition == null || options.focusCondition.value(options.project));
    }

    private void requestPopupFocus() {
        if (wantsFocus() && preferredFocus != null) preferredFocus.requestFocusInWindow();
    }

    private Dimension initialSize() {
        var saved = options.dimensionKey == null ? null : lifetime.bounds(options.project, options.dimensionKey);
        Dimension size = requestedSize != null ? new Dimension(requestedSize) : saved == null ? surface.getPreferredSize() : saved.getSize();
        if (invoker != null && options.stretchWidth) size.width = invoker.getWidth();
        if (invoker != null && options.stretchHeight) size.height = invoker.getHeight();
        return minimumSize(size);
    }

    private Dimension minimumSize(Dimension size) {
        return new Dimension(Math.max(1, Math.max(size.width, options.minimum.width)),
                Math.max(1, Math.max(size.height, options.minimum.height)));
    }

    private Point initialLocation(Point origin, Dimension size, boolean centered) {
        var saved = options.dimensionKey == null || !options.storeLocation ? null : lifetime.bounds(options.project, options.dimensionKey);
        if (requestedLocation != null) return new Point(requestedLocation);
        if (saved != null) return saved.getLocation();
        var point = new Point(origin);
        if (centered) point.translate(-size.width / 2, -size.height / 2);
        else if (options.locateByContent && header.isVisible()) point.translate(0, -header.getPreferredSize().height);
        return point;
    }

    private static Point fit(Point point, Dimension size, Rectangle bounds) {
        return new Point(Math.max(bounds.x, Math.min(point.x, bounds.x + bounds.width - size.width)),
                Math.max(bounds.y, Math.min(point.y, bounds.y + bounds.height - size.height)));
    }

    private void installMoveHandler() {
        var grip = header.isVisible() ? header : surface;
        var drag = new MouseAdapter() {
            Point origin;
            Point offset;
            @Override public void mousePressed(MouseEvent event) {
                origin = event.getLocationOnScreen();
                offset = getLocationOnScreen();
            }
            @Override public void mouseDragged(MouseEvent event) {
                if (origin != null && !disposed) {
                    var next = event.getLocationOnScreen();
                    next.translate(offset.x - origin.x, offset.y - origin.y);
                    setLocation(next);
                }
            }
        };
        grip.addMouseListener(drag);
        grip.addMouseMotionListener(drag);
        onCleanup(() -> { grip.removeMouseListener(drag); grip.removeMouseMotionListener(drag); });
    }

    private void installResizeHandler() {
        var grip = new JLabel("◢");
        grip.setHorizontalAlignment(SwingConstants.RIGHT);
        grip.setCursor(java.awt.Cursor.getPredefinedCursor(java.awt.Cursor.SE_RESIZE_CURSOR));
        var footer = new JPanel(new BorderLayout());
        var decorations = surface.getLayout() instanceof BorderLayout layout ? layout.getLayoutComponent(BorderLayout.SOUTH) : null;
        if (decorations != null) footer.add(decorations, BorderLayout.CENTER);
        footer.add(grip, BorderLayout.EAST);
        surface.add(footer, BorderLayout.SOUTH);
        var drag = new MouseAdapter() {
            Point origin;
            Dimension base;
            @Override public void mousePressed(MouseEvent event) { origin = event.getLocationOnScreen(); base = getSize(); }
            @Override public void mouseDragged(MouseEvent event) {
                if (origin != null && !disposed) {
                    var point = event.getLocationOnScreen();
                    setSize(new Dimension(base.width + point.x - origin.x, base.height + point.y - origin.y));
                }
            }
        };
        grip.addMouseListener(drag);
        grip.addMouseMotionListener(drag);
        onCleanup(() -> { grip.removeMouseListener(drag); grip.removeMouseMotionListener(drag); });
    }

    private void installOutsideEvents() {
        outsideEvents = event -> {
            if (!visible || disposed) return;
            if (event instanceof MouseEvent mouse && mouse.getComponent() != null) {
                var source = mouse.getComponent();
                boolean inside = source == surface || SwingUtilities.isDescendingFrom(source, surface);
                if (!inside && options.cancelOutside && mouse.getID() == MouseEvent.MOUSE_PRESSED) cancel(mouse);
                else if (inside && options.mouseOut != null && mouse.getID() == MouseEvent.MOUSE_EXITED)
                    runOnEdt(() -> { if (options.mouseOut.check(mouse)) cancel(mouse); });
            } else if (event instanceof WindowEvent change && window != null) {
                if (change.getID() == WindowEvent.WINDOW_CLOSING && change.getWindow() == window) cancel();
                else if (options.cancelOnDeactivation && change.getID() == WindowEvent.WINDOW_DEACTIVATED
                        && change.getWindow() == window && !isFocusOwner(change.getOppositeWindow())) cancel();
                else if (options.cancelOnOtherWindow && change.getID() == WindowEvent.WINDOW_OPENED
                        && change.getWindow() != window && !ownedByPopup(change.getWindow())) cancel();
            }
        };
        Toolkit.getDefaultToolkit().addAWTEventListener(outsideEvents, AWTEvent.MOUSE_EVENT_MASK | AWTEvent.WINDOW_EVENT_MASK);
    }

    private boolean isFocusOwner(Window candidate) {
        if (candidate == null) return false;
        if (ownedByPopup(candidate)) return true;
        for (var owner : options.focusOwners) if (SwingUtilities.getWindowAncestor(owner) == candidate) return true;
        return false;
    }

    private boolean ownedByPopup(Window candidate) {
        for (var current = candidate; current != null; current = current.getOwner()) if (current == window) return true;
        return false;
    }

    @Override public void closeOk(InputEvent input) {
        runOnEdt(() -> {
            if (!visible || disposed || closing || !canAccept()) return;
            closing = true;
            try { if (accept(input)) finish(true, false); }
            finally { closing = false; }
        });
    }
    @Override public void cancel(InputEvent input) {
        runOnEdt(() -> { if (canClose()) finish(false, false); });
    }
    @Override public boolean canClose() {
        if (disposed || closing) return false;
        return options.cancelCallback == null || Boolean.TRUE.equals(options.cancelCallback.compute());
    }
    @Override public void dispose() { runOnEdt(() -> finish(false, false)); }

    private void releaseFromWorker() {
        retired = true;
        if (SwingUtilities.isEventDispatchThread()) finish(false, true);
        else SwingUtilities.invokeLater(() -> finish(false, true));
    }

    private void finish(boolean ok, boolean silent) {
        if (disposed) return;
        disposed = true;
        var project = options.project;
        silent |= retired || project != null && project.isDisposed();
        if (visible && options.dimensionKey != null && !silent && !projectingDialog) {
            lifetime.store(project, options.dimensionKey, new Rectangle(getLocationOnScreen(), getSize()));
        }
        visible = false;
        lifetime.remove(this);
        var unbind = disconnect;
        disconnect = null;
        if (unbind != null) unbind.run();
        if (outsideEvents != null) {
            Toolkit.getDefaultToolkit().removeAWTEventListener(outsideEvents);
            outsideEvents = null;
        }
        if (projected != null && !insideProjectedAccept) Bridge.dismissPopupDialog(projected);
        if (window != null) {
            window.dispose();
            window = null;
        }
        if (layer != null) {
            layer.remove(surface);
            layer.revalidate();
            layer.repaint();
            layer = null;
        }
        RuntimeException cleanupFailure = null;
        for (var action : cleanup) {
            try { action.run(); }
            catch (RuntimeException failure) {
                if (cleanupFailure == null) cleanupFailure = failure;
                else if (cleanupFailure != failure) cleanupFailure.addSuppressed(failure);
            }
        }
        cleanup.clear();
        var notify = List.copyOf(listeners);
        listeners.clear();
        var finalAction = finalRunnable;
        finalRunnable = null;
        shortcuts.clear();
        surface.getActionMap().clear();
        surface.getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT).clear();
        try {
            if (!silent && shown) {
                var closed = (Runnable) () -> notifyClosed(ok, notify, finalAction);
                if (projectingDialog) deferredClosed = closed;
                else closed.run();
            }
        } catch (RuntimeException failure) {
            if (cleanupFailure == null) cleanupFailure = failure;
            else if (cleanupFailure != failure) cleanupFailure.addSuppressed(failure);
        }
        if (cleanupFailure != null) throw cleanupFailure;
    }

    private void notifyClosed(boolean ok, List<JBPopupListener> notify, Runnable finalAction) {
        if (retired || options.project != null && options.project.isDisposed()) return;
        if (!ok) canceled();
        var event = new LightweightWindowEvent(this, ok);
        RuntimeException failure = null;
        for (var listener : notify) {
            try { listener.onClosed(event); }
            catch (RuntimeException thrown) {
                if (failure == null) failure = thrown;
                else if (thrown != failure) failure.addSuppressed(thrown);
            }
        }
        try { if (ok && finalAction != null) finalAction.run(); }
        catch (RuntimeException thrown) {
            if (failure == null) failure = thrown;
            else if (thrown != failure) failure.addSuppressed(thrown);
        }
        if (failure != null) throw failure;
    }

    protected final void runOnEdt(Runnable operation) {
        Runnable scoped = () -> {
            var thread = Thread.currentThread();
            var previous = thread.getContextClassLoader();
            thread.setContextClassLoader(loader);
            try { operation.run(); }
            finally { thread.setContextClassLoader(previous); }
        };
        if (SwingUtilities.isEventDispatchThread()) scoped.run();
        else {
            try { SwingUtilities.invokeAndWait(scoped); }
            catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("Interrupted waiting to update a popup", interrupted);
            } catch (InvocationTargetException failure) {
                if (failure.getCause() instanceof RuntimeException error) throw error;
                if (failure.getCause() instanceof Error error) throw error;
                throw new IllegalStateException(failure.getCause());
            }
        }
    }

    private void updateBorder() {
        var color = options.borderColor == null ? new Color(0, 0, 0, 72) : options.borderColor;
        var border = options.border ? BorderFactory.createLineBorder(color) : BorderFactory.createEmptyBorder();
        surface.setBorder(options.shadow ? BorderFactory.createCompoundBorder(BorderFactory.createMatteBorder(0, 0, 2, 2,
                new Color(0, 0, 0, 40)), border) : border);
    }

    private void installAd(String text, int alignment) {
        ad.setText(text);
        ad.setHorizontalAlignment(alignment);
        surface.add(ad, BorderLayout.SOUTH);
    }

    public static List<JBPopup> visiblePopups() {
        var service = ApplicationManager.getApplication().getServiceIfCreated(Lifetime.class);
        return service == null ? List.of() : new ArrayList<>(service.visiblePopups());
    }

    @Override public JComponent getContent() { return surface; }
    @Override public Component getOwner() { return invoker; }
    @Override public boolean isDisposed() { return disposed || retired; }
    @Override public boolean isVisible() { return visible && !retired; }
    @Override public boolean canShow() { return !shown && !isDisposed(); }
    @Override public boolean isPersistent() { return !options.cancelOutside; }
    @Override public boolean isModalContext() { return options.modalContext; }
    @Override public boolean isNativePopup() { return window != null; }
    @Override public boolean isCancelKeyEnabled() { return options.escape; }
    @Override public boolean isFocused() {
        var focus = KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner();
        return focus != null && (focus == surface || SwingUtilities.isDescendingFrom(focus, surface));
    }
    @Override public void setRequestFocus(boolean focus) { runOnEdt(() -> options.requestFocus = focus); }
    @Override public void setUiVisible(boolean value) {
        runOnEdt(() -> {
            if (disposed || !shown) return;
            if (projectingDialog && !value) { cancel(); return; }
            visible = value;
            if (window == null) surface.setVisible(value);
            else window.setVisible(value);
        });
    }
    @Override public void setCaption(String value) {
        runOnEdt(() -> {
            options.title = value;
            caption.setText(value);
            if (value != null) header.setVisible(true);
            if (projected != null) projected.setTitle(value);
        });
    }
    @Override public void setCaptionIcon(Icon icon) { runOnEdt(() -> caption.setIcon(icon)); }
    @Override public void setCaptionIconPosition(boolean before) {
        runOnEdt(() -> caption.setHorizontalTextPosition(before ? SwingConstants.TRAILING : SwingConstants.LEADING));
    }
    @Override public void setAdText(String text, int alignment) { runOnEdt(() -> installAd(text, alignment)); }
    @Override public Dimension getSize() {
        return window != null ? window.getSize() : shown && surface.getWidth() > 0 ? surface.getSize() : initialSize();
    }
    @Override public void setSize(Dimension value) {
        runOnEdt(() -> {
            requestedSize = minimumSize(value);
            if (window != null) window.setSize(requestedSize);
            else if (layer != null) surface.setSize(requestedSize);
            else surface.setPreferredSize(requestedSize);
        });
    }
    @Override public void setMinimumSize(Dimension value) {
        runOnEdt(() -> {
            options.minimum = new Dimension(value);
            if (window != null) window.setMinimumSize(value);
            if (shown) setSize(getSize());
        });
    }
    @Override public Point getLocationOnScreen() {
        if (window != null) return window.getLocation();
        if (placement != null) return new Point(placement);
        return requestedLocation == null ? new Point() : new Point(requestedLocation);
    }
    @Override public void setLocation(Point value) {
        runOnEdt(() -> {
            requestedLocation = new Point(value);
            placement = new Point(value);
            if (window != null) window.setLocation(value);
            else if (layer != null) surface.setLocation(value);
        });
    }
    @Override public void moveToFitScreen() {
        runOnEdt(() -> {
            if (window != null) setLocation(fit(getLocationOnScreen(), getSize(), window.getGraphicsConfiguration().getBounds()));
            else if (layer != null) setLocation(fit(getLocationOnScreen(), getSize(), new Rectangle(layer.getSize())));
        });
    }
    @Override public void setUserData(List<Object> values) { runOnEdt(() -> userData = List.copyOf(values)); }
    @Override public <T> T getUserData(Class<T> type) {
        for (var value : userData) if (type.isInstance(value)) return type.cast(value);
        return null;
    }
    @Override public void addListener(JBPopupListener listener) { runOnEdt(() -> { if (!disposed) listeners.add(Objects.requireNonNull(listener)); }); }
    @Override public void removeListener(JBPopupListener listener) { runOnEdt(() -> listeners.remove(listener)); }
    @Override public void setFinalRunnable(Runnable operation) { runOnEdt(() -> finalRunnable = operation); }
    @Override public boolean dispatchKeyEvent(KeyEvent event) {
        if (!visible || disposed || event.getID() != KeyEvent.KEY_PRESSED) return false;
        var action = shortcuts.get(KeyStroke.getKeyStrokeForEvent(event));
        if (action != null) runOnEdt(() -> action.actionPerformed(new ActionEvent(surface, ActionEvent.ACTION_PERFORMED, "Popup shortcut")));
        else if (event.getKeyCode() == KeyEvent.VK_ESCAPE && options.escape) cancel(event);
        else if (event.getKeyCode() == KeyEvent.VK_ENTER && enterEnabled) closeOk(event);
        else return false;
        event.consume();
        return true;
    }
    @Override public Point getBestPositionFor(DataContext context) { return JBPopupFactory.getInstance().guessBestPopupLocation(context).getScreenPoint(); }
}
