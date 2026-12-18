package com.intellij.codeInsight.lookup.impl;

import com.intellij.codeInsight.AutoPopupController;
import com.intellij.codeInsight.completion.CompletionResult;
import com.intellij.codeInsight.completion.CompletionSession;
import com.intellij.codeInsight.completion.PrefixMatcher;
import com.intellij.codeInsight.lookup.*;
import com.intellij.openapi.Disposable;
import com.intellij.openapi.application.Application;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.editor.EditorFactory;
import com.intellij.openapi.editor.event.DocumentEvent;
import com.intellij.openapi.editor.event.DocumentListener;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.Disposer;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Font;
import java.awt.GraphicsEnvironment;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.event.ActionEvent;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;
import javax.swing.AbstractAction;
import javax.swing.DefaultListCellRenderer;
import javax.swing.DefaultListModel;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JScrollPane;
import javax.swing.KeyStroke;
import javax.swing.ListSelectionModel;
import javax.swing.SwingUtilities;
import javax.swing.event.PopupMenuEvent;
import javax.swing.event.PopupMenuListener;
import javax.swing.text.JTextComponent;
import potpourri.WindowPool;

/** A worker-owned lookup backed by a Swing model and an immutable completion query. */
public class LookupImpl implements LookupEx, Disposable {
    private final Editor editor;
    private final Application owner = ApplicationManager.getApplication();
    private final ClassLoader loader = WindowPool.pluginCallerLoader();
    private final CompletionSession session;
    private final long stamp;
    private final int caretOffset;
    private final int lookupStart;
    private final Consumer<LookupImpl> released;
    private final LookupArranger arranger;
    private final Map<LookupElement, CompletionResult> choices = new IdentityHashMap<>();
    private final Map<LookupElement, LookupElementPresentation> rendering = new IdentityHashMap<>();
    private final List<LookupListener> listeners = new CopyOnWriteArrayList<>();
    private final List<String> advertisements = new ArrayList<>();
    private final List<Runnable> restoreBindings = new ArrayList<>();
    private final DefaultListModel<LookupElement> model = new DefaultListModel<>();
    private final JList<LookupElement> list = new JList<>(model);
    private final JPanel content = new JPanel(new BorderLayout());
    private final Disposable documentListener = Disposer.newDisposable("Lookup document listener");
    private final long createdAt = System.currentTimeMillis();

    private LookupPresentation presentation = new LookupPresentation.Builder().build();
    private JPopupMenu popup;
    private LookupFocusDegree focusDegree = LookupFocusDegree.FOCUSED;
    private volatile boolean disposed;
    private volatile boolean retired;
    private volatile boolean shown;
    private long shownAt;
    private boolean above;
    private boolean touched;
    private boolean refreshing;
    private boolean finishing;
    private boolean guarding;

    public LookupImpl(Editor editor, CompletionSession session, LookupElement[] items, String prefix,
                      LookupArranger arranger, Consumer<LookupImpl> released) {
        this.editor = Objects.requireNonNull(editor);
        this.session = session;
        this.arranger = Objects.requireNonNull(arranger);
        this.released = Objects.requireNonNull(released);
        stamp = editor.getDocument().getModificationStamp();
        caretOffset = editor.getCaretModel().getCurrentCaret().getSelectionEnd();
        lookupStart = session == null ? Math.max(0, caretOffset - prefix.length()) : session.getLookupStart();
        list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        list.getAccessibleContext().setAccessibleName("Completion suggestions");
        list.setCellRenderer(new DefaultListCellRenderer() {
            @Override public Component getListCellRendererComponent(JList<?> source, Object value, int index,
                                                                    boolean selected, boolean focused) {
                var cell = (JLabel) super.getListCellRendererComponent(source, value, index, selected, focused);
                var item = rendering.get(value);
                if (item == null) return cell;
                String label = item.getItemText();
                if (label == null) label = ((LookupElement) value).getLookupString();
                if (item.getTailText() != null) label += item.getTailText();
                if (item.getTypeText() != null) label += "   " + item.getTypeText();
                cell.setText(label);
                cell.putClientProperty("html.disable", true);
                cell.setIcon(item.getIcon());
                if (item.getItemTextForeground() != null && !selected) cell.setForeground(item.getItemTextForeground());
                int style = (item.isItemTextBold() ? Font.BOLD : 0) | (item.isItemTextItalic() ? Font.ITALIC : 0);
                if (style != 0) cell.setFont(cell.getFont().deriveFont(style));
                return cell;
            }
        });
        list.addListSelectionListener(event -> {
            if (disposed || refreshing || event.getValueIsAdjusting()) return;
            touched = true;
            var selected = new LookupEvent(this, getCurrentItem(), AUTO_INSERT_SELECT_CHAR);
            inWorker(() -> listeners.forEach(listener -> listener.currentItemChanged(selected)));
        });
        list.addMouseListener(new MouseAdapter() {
            @Override public void mouseClicked(MouseEvent event) {
                int row = list.locationToIndex(event.getPoint());
                if (event.getClickCount() == 2 && SwingUtilities.isLeftMouseButton(event) && row >= 0
                        && list.getCellBounds(row, row).contains(event.getPoint())) {
                    inWorker(() -> {
                        list.setSelectedIndex(row);
                        finishLookup(NORMAL_SELECT_CHAR);
                    });
                }
            }
        });
        content.add(new JScrollPane(list));
        if (session != null) {
            advertisements.addAll(session.getAdvertisements());
            for (var result : session.getResults()) {
                var item = result.getLookupElement();
                choices.put(item, result);
                register(item, result.getPrefixMatcher());
            }
        } else {
            var matcher = new com.intellij.codeInsight.completion.PlainPrefixMatcher(prefix);
            for (var item : items) if (item.isValid()) register(item, matcher);
        }
        refreshUi(false, false);
        if (!advertisements.isEmpty() && !Boolean.TRUE.equals(editor.getUserData(AutoPopupController.NO_ADS))) {
            var footer = new JLabel(advertisements.get(0));
            footer.putClientProperty("html.disable", true);
            content.add(footer, BorderLayout.SOUTH);
        }
        installKeys(list);
    }

    private void register(LookupElement item, PrefixMatcher matcher) {
        var label = LookupElementPresentation.renderElement(item);
        label.freeze();
        rendering.put(item, label);
        arranger.registerMatcher(item, matcher);
        arranger.addElement(item, label);
    }

    public LookupArranger getArranger() { return arranger; }
    public JList<LookupElement> getList() { return list; }
    public boolean isShown() { return shown && !disposed; }
    public boolean isLookupDisposed() { return disposed; }
    public long getCreatedTimestampMillis() { return createdAt; }
    public long getShownTimestampMillis() { return shownAt; }
    public boolean isAvailableToUser() { return isShown() && isCurrent(); }
    public int getSelectedIndex() { return list.getSelectedIndex(); }
    public void setSelectedIndex(int index) { onEdt(() -> list.setSelectedIndex(index)); }
    public void markSelectionTouched() { touched = true; }
    public void setSelectionTouched(boolean value) { touched = value; }

    @Override public int getLookupStart() { return lookupStart; }
    public int getLookupOriginalStart() { return lookupStart; }
    @Override public LookupElement getCurrentItem() { return disposed ? null : list.getSelectedValue(); }
    @Override public void addLookupListener(LookupListener listener) {
        if (!disposed) {
            checkOwner();
            listeners.add(Objects.requireNonNull(listener));
        }
    }
    @Override public void removeLookupListener(LookupListener listener) {
        if (!disposed) {
            checkOwner();
            listeners.remove(listener);
        }
    }
    @Override public Rectangle getBounds() { return (popup == null ? content : popup).getBounds(); }
    @Override public Rectangle getCurrentItemBounds() {
        int selected = list.getSelectedIndex();
        return selected < 0 ? null : list.getCellBounds(selected, selected);
    }
    @Override public boolean isPositionedAboveCaret() { return above; }
    @Override public PsiElement getPsiElement() { return session == null ? null : session.getParameters().getPosition(); }
    @Override public Editor getEditor() { return editor; }
    @Override public Editor getTopLevelEditor() { return editor; }
    @Override public Project getProject() { return editor.getProject(); }
    @Override public PsiFile getPsiFile() { return session == null ? null : session.getParameters().getOriginalFile(); }
    @Override public boolean isCompletion() { return arranger.isCompletion(); }
    @Override public List<LookupElement> getItems() { return Collections.list(model.elements()); }
    @Override public boolean isFocused() { return isShown() && focusDegree == LookupFocusDegree.FOCUSED; }
    @Override public String itemPattern(LookupElement item) { return arranger.itemPattern(item); }
    @Override public PrefixMatcher itemMatcher(LookupElement item) { return arranger.itemMatcher(item); }
    @Override public boolean isSelectionTouched() { return touched; }
    @Override public List<String> getAdvertisements() { return List.copyOf(advertisements); }
    @Override public Component getComponent() { return content; }
    @Override public LookupPresentation getPresentation() { return presentation; }

    public LookupFocusDegree getLookupFocusDegree() { return focusDegree; }
    public void setLookupFocusDegree(LookupFocusDegree value) {
        onEdt(() -> {
            if (disposed || value == focusDegree) return;
            focusDegree = Objects.requireNonNull(value);
            listeners.forEach(LookupListener::focusDegreeChanged);
        });
    }

    @Override public void setPresentation(LookupPresentation value) {
        onEdt(() -> {
            presentation = Objects.requireNonNull(value);
            refreshUi(false, false);
        });
    }

    @Override public void setCurrentItem(LookupElement item) {
        onEdt(() -> {
            if (disposed) return;
            if (item == null) list.clearSelection();
            else if (!model.contains(item)) throw new IllegalArgumentException("The selected item is outside this lookup");
            else list.setSelectedValue(item, true);
        });
    }

    public boolean isCurrent() {
        var project = getProject();
        return !disposed && !retired && !owner.isDisposed() && !WindowPool.isWindowDisposed(loader) && !editor.isDisposed()
                && project != null && !project.isDisposed()
                && editor.getDocument().getModificationStamp() == stamp
                && editor.getCaretModel().getCurrentCaret().getSelectionEnd() == caretOffset
                && (session == null || session.isCurrent());
    }

    public boolean showLookup() {
        var success = new boolean[1];
        onEdt(() -> {
            if (!isCurrent() || model.isEmpty()) return;
            if (shown) { success[0] = true; return; }
            shown = true;
            shownAt = System.currentTimeMillis();
            installKeys(editor.getContentComponent());
            EditorFactory.getInstance().getEventMulticaster().addDocumentListener(new DocumentListener() {
                @Override public void documentChanged(DocumentEvent event) {
                    if (event.getDocument() == editor.getDocument() && !finishing && !guarding)
                        inWorker(() -> hideLookup(false));
                }
            }, documentListener);
            openSwingPopup();
            var event = new LookupEvent(this, false);
            listeners.forEach(listener -> listener.lookupShown(event));
            listeners.forEach(LookupListener::firstElementShown);
            success[0] = !disposed;
        });
        return success[0];
    }

    public void refreshUi(boolean mayCheckReused, boolean onExplicitAction) {
        if (disposed) return;
        var previous = getCurrentItem();
        var ordered = arranger.arrangeItems(this, onExplicitAction);
        var items = new ArrayList<>(ordered.first);
        int index = ordered.second;
        if (!presentation.getMostRelevantOnTop()) {
            Collections.reverse(items);
            index = items.size() - index - 1;
        }
        refreshing = true;
        try {
            model.clear();
            model.addAll(items);
            int visibleRows = Math.max(1, Math.min(model.size(), presentation.getMaxVisibleItemsCount()));
            list.setVisibleRowCount(visibleRows);
            if (previous != null && model.contains(previous)) list.setSelectedValue(previous, true);
            else if (!model.isEmpty()) list.setSelectedIndex(Math.max(0, Math.min(index, model.size() - 1)));
        } finally {
            refreshing = false;
        }
        listeners.forEach(LookupListener::uiRefreshed);
    }

    @Override public boolean performGuardedChange(Runnable change) {
        Objects.requireNonNull(change);
        var retained = new boolean[1];
        onEdt(() -> {
            if (!isCurrent()) return;
            guarding = true;
            try { change.run(); }
            finally {
                guarding = false;
                retained[0] = isCurrent();
                if (!retained[0]) close(false, null, false);
            }
        });
        return retained[0];
    }

    public void finishLookup(char completionChar) { finishLookup(completionChar, getCurrentItem()); }

    public void finishLookup(char completionChar, LookupElement item) {
        onEdt(() -> {
            if (disposed || !shown || finishing || item == null) return;
            if (!isCurrent()) { close(false, null, false); return; }
            var choice = choices.get(item);
            if (choice == null) throw new IllegalStateException("Insertion requires a committed PSI file and a current lookup item");
            var event = new LookupEvent(this, item, completionChar);
            finishing = true;
            try {
                for (var listener : listeners) {
                    if (!listener.beforeItemSelected(event)) return;
                    if (disposed) return;
                }
                session.insert(choice, completionChar);
                close(false, event, false);
            } catch (RuntimeException | Error failure) {
                try { close(false, null, false); }
                catch (RuntimeException | Error cleanup) {
                    if (cleanup != failure) failure.addSuppressed(cleanup);
                }
                throw failure;
            } finally {
                finishing = false;
            }
        });
    }

    @Override public void showElementActions(InputEvent input) {
        throw new UnsupportedOperationException("Lookup element actions require an action provider");
    }

    public void hide() { hideLookup(false); }
    @Override public void hideLookup(boolean explicitly) { onEdt(() -> close(explicitly, null, false)); }

    @Override public void dispose() { onEdt(() -> close(false, null, false)); }

    /** Releases a closed project's popup without running retired plugin listeners. */
    public void retire() {
        retired = true;
        if (SwingUtilities.isEventDispatchThread()) inWorker(() -> close(false, null, true));
        else SwingUtilities.invokeLater(() -> inWorker(() -> close(false, null, true)));
    }

    private void close(boolean explicitly, LookupEvent accepted, boolean silent) {
        if (disposed) return;
        disposed = true;
        boolean wasShown = shown;
        shown = false;
        Disposer.dispose(documentListener);
        for (var restore : restoreBindings) restore.run();
        restoreBindings.clear();
        if (popup != null) {
            popup.setVisible(false);
            popup.removeAll();
            popup = null;
        }
        try {
            if (!silent && wasShown && !owner.isDisposed() && !WindowPool.isWindowDisposed(loader)) {
                if (accepted == null) {
                    var canceled = new LookupEvent(this, explicitly);
                    listeners.forEach(listener -> listener.lookupCanceled(canceled));
                } else {
                    arranger.itemSelected(accepted.getItem(), accepted.getCompletionChar());
                    listeners.forEach(listener -> listener.itemSelected(accepted));
                }
            }
        } finally {
            listeners.clear();
            rendering.clear();
            choices.clear();
            model.clear();
            released.accept(this);
        }
    }

    private void installKeys(JComponent target) {
        boolean traversal = target.getFocusTraversalKeysEnabled();
        target.setFocusTraversalKeysEnabled(false);
        restoreBindings.add(() -> target.setFocusTraversalKeysEnabled(traversal));
        installKey(target, KeyEvent.VK_ENTER, () -> finishLookup(NORMAL_SELECT_CHAR));
        installKey(target, KeyEvent.VK_TAB, () -> finishLookup(REPLACE_SELECT_CHAR));
        installKey(target, KeyEvent.VK_ESCAPE, () -> hideLookup(true));
        installKey(target, KeyEvent.VK_UP, () -> moveSelection(-1));
        installKey(target, KeyEvent.VK_DOWN, () -> moveSelection(1));
    }

    private void moveSelection(int delta) {
        if (model.isEmpty()) return;
        int target = Math.max(0, Math.min(model.size() - 1, list.getSelectedIndex() + delta));
        list.setSelectedIndex(target);
        list.ensureIndexIsVisible(target);
    }

    private void installKey(JComponent target, int code, Runnable action) {
        var key = KeyStroke.getKeyStroke(code, 0);
        var inputs = target.getInputMap(JComponent.WHEN_FOCUSED);
        var actions = target.getActionMap();
        var local = inputs.keys();
        Object previous = local != null && java.util.Arrays.asList(local).contains(key) ? inputs.get(key) : null;
        var token = new Object();
        inputs.put(key, token);
        actions.put(token, new AbstractAction() {
            @Override public void actionPerformed(ActionEvent event) { if (!disposed) inWorker(action); }
        });
        restoreBindings.add(() -> {
            actions.remove(token);
            if (inputs.get(key) == token) {
                if (previous == null) inputs.remove(key);
                else inputs.put(key, previous);
            }
        });
    }

    private void openSwingPopup() {
        var anchor = editor.getContentComponent();
        if (GraphicsEnvironment.isHeadless() || !anchor.isShowing()) return;
        popup = new JPopupMenu();
        popup.setFocusable(false);
        popup.add(content);
        popup.addPopupMenuListener(new PopupMenuListener() {
            @Override public void popupMenuWillBecomeVisible(PopupMenuEvent event) {}
            @Override public void popupMenuWillBecomeInvisible(PopupMenuEvent event) { inWorker(() -> hideLookup(false)); }
            @Override public void popupMenuCanceled(PopupMenuEvent event) { inWorker(() -> hideLookup(true)); }
        });
        Rectangle location = new Rectangle(0, 0, 0, 20);
        if (anchor instanceof JTextComponent text) {
            try {
                var bounds = text.modelToView2D(caretOffset);
                if (bounds != null) location = bounds.getBounds();
            } catch (javax.swing.text.BadLocationException ignored) {
                // A custom editor view can lag behind its document.
            }
        }
        int height = popup.getPreferredSize().height;
        var screen = anchor.getGraphicsConfiguration().getBounds();
        var caret = new Point(location.x, location.y);
        SwingUtilities.convertPointToScreen(caret, anchor);
        above = presentation.getPositionStrategy() == LookupPositionStrategy.ONLY_ABOVE
                || caret.y + location.height + height > screen.getMaxY() && caret.y - height >= screen.getMinY();
        popup.show(anchor, location.x, above ? location.y - height : location.y + location.height);
    }

    private void checkOwner() {
        if (owner.isDisposed() || ApplicationManager.getApplication() != owner)
            throw new IllegalStateException("The lookup belongs to another or closed worker");
    }

    private void onEdt(Runnable operation) {
        if (disposed || retired) return;
        checkOwner();
        if (SwingUtilities.isEventDispatchThread()) inWorker(operation);
        else owner.invokeAndWait(() -> inWorker(operation));
    }

    private void inWorker(Runnable operation) {
        var thread = Thread.currentThread();
        var previous = thread.getContextClassLoader();
        thread.setContextClassLoader(loader);
        try { operation.run(); }
        finally { thread.setContextClassLoader(previous); }
    }
}
