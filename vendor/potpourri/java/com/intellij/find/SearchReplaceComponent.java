package com.intellij.find;

import com.intellij.ide.DataManager;
import com.intellij.openapi.actionSystem.*;
import com.intellij.openapi.editor.impl.EditorHeaderComponent;
import com.intellij.openapi.editor.impl.SearchReplaceFacade;
import com.intellij.openapi.progress.ProcessCanceledException;
import com.intellij.openapi.project.Project;
import com.intellij.ui.JBColor;
import com.intellij.ui.OnePixelSplitter;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.util.ArrayDeque;
import java.util.EventListener;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;
import javax.swing.*;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.text.JTextComponent;

public final class SearchReplaceComponent extends EditorHeaderComponent
        implements SearchReplaceFacade, UiDataProvider, DataProvider {
    public static final int RIGHT_PANEL_WEST_OFFSET = 13;
    private static final int HISTORY_LIMIT = 20;
    private final Project project;
    private final JComponent target;
    private final SearchSession session;
    private final DataProvider delegate;
    private final Runnable closeAction, replaceAction;
    private final boolean multilineEnabled, searchOnly;
    private final JTextArea search = new JTextArea(1, 24), replacement = new JTextArea(1, 24);
    private final JPanel replacementRow, replaceControls;
    private final JLabel status = new JLabel();
    private final JButton replaceButton = new JButton("Replace");
    private final ActionToolbar searchToolbar, replaceToolbar;
    private final ArrayDeque<String> searchHistory = new ArrayDeque<>(), replacementHistory = new ArrayDeque<>();
    private final CopyOnWriteArrayList<Listener> listeners = new CopyOnWriteArrayList<>();
    private final Color regularBackground;
    private boolean multiline, updating;
    private boolean notifying;

    public interface Listener extends EventListener {
        default void searchFieldDocumentChanged() {}
        default void replaceFieldDocumentChanged() {}
        default void multilineStateChanged() {}
        default void toggleSearchReplaceMode() {}
    }

    public static Builder buildFor(Project project, JComponent target, SearchSession session) {
        return new Builder(project, target, session);
    }

    public static Builder buildFor(Project project, JComponent target) {
        return buildFor(project, target, null);
    }

    private SearchReplaceComponent(Builder builder) {
        project = builder.project;
        target = builder.target;
        delegate = builder.delegate;
        multilineEnabled = builder.multilineEnabled;
        searchOnly = builder.searchOnly;
        if (builder.session != null) {
            session = builder.session;
            replaceAction = builder.replaceAction;
            closeAction = builder.closeAction == null ? session::close : builder.closeAction;
        } else if (target instanceof JTextComponent text) {
            var textSession = new TextSession(text);
            session = textSession;
            replaceAction = builder.replaceAction == null ? textSession::replaceSelection : builder.replaceAction;
            closeAction = builder.closeAction == null ? textSession::close : builder.closeAction;
            addListener(new Listener() {
                @Override public void searchFieldDocumentChanged() {
                    textSession.model.setStringToFind(search.getText());
                }

                @Override public void replaceFieldDocumentChanged() {
                    textSession.model.setStringToReplace(replacement.getText());
                }
            });
            textSession.model.addObserver(ignored -> textSession.refresh());
        } else {
            throw new IllegalArgumentException("Search requires a text component or an explicit search session");
        }
        regularBackground = search.getBackground();
        if (builder.searchActions.getChildrenCount() == 0) {
            builder.searchActions.add(new com.intellij.find.editorHeaderActions.PrevOccurrenceAction());
            builder.searchActions.add(new com.intellij.find.editorHeaderActions.NextOccurrenceAction());
            builder.searchActions.add(new com.intellij.find.editorHeaderActions.ToggleMatchCase());
            builder.searchActions.add(new com.intellij.find.editorHeaderActions.ToggleWholeWordsOnlyAction());
            builder.searchActions.add(new com.intellij.find.editorHeaderActions.ToggleRegex());
        }
        searchToolbar = toolbar("SearchHeader", builder.searchActions);
        replaceToolbar = toolbar("ReplaceHeader", builder.replaceActions);

        var fields = new JPanel();
        fields.setLayout(new BoxLayout(fields, BoxLayout.Y_AXIS));
        fields.add(field(search, searchHistory));
        replacementRow = field(replacement, replacementHistory);
        fields.add(replacementRow);

        var controls = new JPanel();
        controls.setLayout(new BoxLayout(controls, BoxLayout.Y_AXIS));
        var searchControls = new JPanel(new BorderLayout());
        searchControls.add(searchToolbar.getComponent(), BorderLayout.CENTER);
        controls.add(searchControls);
        replaceControls = new JPanel(new BorderLayout());
        replaceButton.setVisible(builder.replaceActions.getChildrenCount() == 0);
        replaceButton.addActionListener(event -> replace());
        replaceControls.add(replaceButton, BorderLayout.LINE_START);
        replaceControls.add(replaceToolbar.getComponent(), BorderLayout.CENTER);
        controls.add(replaceControls);
        setReplaceVisible(session.getFindModel().isReplaceState());

        var splitter = new OnePixelSplitter(false, 0.6f);
        splitter.setFirstComponent(fields);
        splitter.setSecondComponent(controls);
        add(splitter, BorderLayout.CENTER);

        var close = new JButton("Close");
        close.addActionListener(event -> close());
        var header = new JPanel(new BorderLayout());
        header.add(status, BorderLayout.CENTER);
        header.add(close, BorderLayout.LINE_END);
        if (!searchOnly) {
            var mode = new JButton("Search / Replace");
            mode.addActionListener(event -> setSearchMode(!replacementRow.isVisible()));
            header.add(mode, BorderLayout.LINE_START);
        }
        add(header, BorderLayout.NORTH);
        if (builder.separator) setBorder(BorderFactory.createMatteBorder(0, 0, 1, 0, JBColor.border()));

        observe(search, Listener::searchFieldDocumentChanged);
        observe(replacement, Listener::replaceFieldDocumentChanged);
        bind(search, KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0), "next", () -> {
            addTextToRecent(search);
            session.searchForward();
        });
        bind(search, KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, KeyEvent.SHIFT_DOWN_MASK), "previous", session::searchBackward);
        bind(replacement, KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0), "replace", this::replace);
        if (multilineEnabled) {
            bind(search, KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, KeyEvent.ALT_DOWN_MASK), "newline",
                    () -> search.replaceSelection("\n"));
            bind(replacement, KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, KeyEvent.ALT_DOWN_MASK), "newline",
                    () -> replacement.replaceSelection("\n"));
        }
        bind(search, KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), "close", this::close);
        bind(replacement, KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), "close", this::close);
        var model = session.getFindModel();
        if (builder.session == null) {
            update(model.getStringToFind(), model.getStringToReplace(), model.isReplaceState(), model.isMultiline());
        } else {
            updating = true;
            search.setText(model.getStringToFind());
            replacement.setText(model.getStringToReplace());
            multiline = multilineEnabled && model.isMultiline();
            search.setRows(multiline ? 3 : 1);
            replacement.setRows(multiline ? 3 : 1);
            updating = false;
        }
    }

    private ActionToolbar toolbar(String place, DefaultActionGroup actions) {
        var toolbar = ActionManager.getInstance().createActionToolbar(place, actions, true);
        toolbar.setTargetComponent(this);
        return toolbar;
    }

    private JPanel field(JTextArea text, ArrayDeque<String> history) {
        var row = new JPanel(new BorderLayout(4, 0));
        row.add(new JScrollPane(text, JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED,
                JScrollPane.HORIZONTAL_SCROLLBAR_AS_NEEDED), BorderLayout.CENTER);
        var commands = new JPanel(new BorderLayout());
        var recent = new JButton("Recent");
        recent.addActionListener(event -> {
            var popup = new JPopupMenu();
            for (String value : history) {
                var item = new JMenuItem(value);
                item.addActionListener(ignored -> text.setText(value));
                popup.add(item);
            }
            if (popup.getComponentCount() != 0 && recent.isShowing()) popup.show(recent, 0, recent.getHeight());
        });
        commands.add(recent, BorderLayout.LINE_START);
        row.add(commands, BorderLayout.LINE_END);
        return row;
    }

    private void observe(JTextComponent field, Consumer<Listener> changed) {
        field.getDocument().addDocumentListener(new DocumentListener() {
            @Override public void insertUpdate(DocumentEvent event) { fire(changed); }
            @Override public void removeUpdate(DocumentEvent event) { fire(changed); }
            @Override public void changedUpdate(DocumentEvent event) { fire(changed); }
        });
    }

    private void fire(Consumer<Listener> callback) {
        if (updating) return;
        notifying = true;
        try {
            listeners.forEach(callback);
        } finally {
            notifying = false;
        }
    }

    private static void bind(JTextComponent field, KeyStroke stroke, String name, Runnable operation) {
        field.getInputMap().put(stroke, name);
        field.getActionMap().put(name, new AbstractAction() {
            @Override public void actionPerformed(ActionEvent event) { operation.run(); }
        });
    }

    @Override public void addNotify() {
        super.addNotify();
        updateActions();
    }

    public void addListener(Listener listener) { listeners.add(Objects.requireNonNull(listener)); }
    public Project getProject() { return project; }
    public SearchSession getSearchSession() { return session; }
    public JTextComponent getSearchTextComponent() { return search; }
    public JTextComponent getReplaceTextComponent() { return replacement; }
    public boolean isMultiline() { return multiline; }
    public void requestFocusInTheSearchFieldAndSelectContent(Project owner) {
        search.requestFocusInWindow();
        search.selectAll();
    }

    public void update(String query, String value, boolean mayReplace, boolean requestMultiline) {
        boolean searchChanged = !search.getText().equals(query);
        boolean replaceChanged = !replacement.getText().equals(value);
        if (notifying && (searchChanged || replaceChanged)) {
            SwingUtilities.invokeLater(() -> update(query, value, mayReplace, requestMultiline));
            return;
        }
        boolean nextMultiline = multilineEnabled && requestMultiline;
        boolean multilineChanged = multiline != nextMultiline;
        updating = true;
        try {
            if (searchChanged) search.setText(query);
            if (replaceChanged) replacement.setText(value);
            if (multilineChanged) {
                multiline = nextMultiline;
                search.setRows(multiline ? 3 : 1);
                replacement.setRows(multiline ? 3 : 1);
            }
            setReplaceVisible(mayReplace);
        } finally {
            updating = false;
        }
        if (searchChanged) fire(Listener::searchFieldDocumentChanged);
        if (replaceChanged) fire(Listener::replaceFieldDocumentChanged);
        if (multilineChanged) fire(Listener::multilineStateChanged);
        updateActions();
        revalidate();
    }

    public void focusSearch(boolean replace) {
        setVisible(true);
        setSearchMode(replace);
        requestFocusInTheSearchFieldAndSelectContent(project);
    }

    private void setSearchMode(boolean replace) {
        if (searchOnly || replacementRow.isVisible() == replace) return;
        update(search.getText(), replacement.getText(), replace, multiline);
        if (session instanceof TextSession) session.getFindModel().setReplaceState(replace);
        listeners.forEach(Listener::toggleSearchReplaceMode);
    }

    private void setReplaceVisible(boolean visible) {
        replacementRow.setVisible(!searchOnly && visible);
        replaceControls.setVisible(replacementRow.isVisible());
    }

    public void updateActions() {
        searchToolbar.updateActionsImmediately();
        replaceToolbar.updateActionsImmediately();
        replaceButton.setEnabled(replaceAction != null && session.hasMatches() && !session.isSearchInProgress());
    }

    public void addTextToRecent(JTextComponent field) {
        var history = field == search ? searchHistory : field == replacement ? replacementHistory : null;
        if (history == null || field.getText().isBlank()) return;
        String value = field.getText();
        history.remove(value);
        history.addFirst(value);
        if (history.size() > HISTORY_LIMIT) history.removeLast();
    }

    public void replace() {
        if (!replacementRow.isVisible() || replaceAction == null || !replaceButton.isEnabled()) return;
        addTextToRecent(search);
        addTextToRecent(replacement);
        replaceAction.run();
        updateActions();
    }

    public void close() { closeAction.run(); }

    public void setStatusText(String value) { status.setText(value); }
    public String getStatusText() { return status.getText(); }
    public Color getStatusColor() { return status.getForeground(); }
    public void setRegularBackground() {
        search.setBackground(regularBackground);
        status.setForeground(JBColor.foreground());
    }

    public void setNotFoundBackground() {
        search.setBackground(JBColor.namedColor("TextField.errorBackground", 0xffe6e7, 0x653539));
        status.setForeground(JBColor.RED);
    }

    @Override public void configureUI(boolean islands) { setOpaque(islands); }

    @Override public void uiDataSnapshot(DataSink sink) {
        sink.set(CommonDataKeys.PROJECT, project);
        sink.set(SearchSession.KEY, session);
    }

    @Override public Object getData(String id) {
        Object value = delegate == null ? null : delegate.getData(id);
        if (value != null || SwingUtilities.isDescendingFrom(target, this)) return value;
        return DataManager.getInstance().getDataContext(target).getData(id);
    }

    public static final class Builder {
        private final Project project;
        private final JComponent target;
        private final SearchSession session;
        private final DefaultActionGroup searchActions = new DefaultActionGroup(), replaceActions = new DefaultActionGroup();
        private DataProvider delegate;
        private Runnable closeAction, replaceAction;
        private boolean multilineEnabled = true, searchOnly;
        private boolean separator = true;

        private Builder(Project project, JComponent target, SearchSession session) {
            this.project = project;
            this.target = Objects.requireNonNull(target);
            this.session = session;
        }

        public Builder withDataProvider(DataProvider value) { delegate = value; return this; }
        public Builder withCloseAction(Runnable value) { closeAction = value; return this; }
        public Builder withReplaceAction(Runnable value) { replaceAction = value; return this; }
        public Builder withShowOnlySearchPanel() { searchOnly = true; return this; }
        public Builder withMultilineEnabled(boolean value) { multilineEnabled = value; return this; }
        public Builder withoutSeparator() { separator = false; return this; }

        public Builder withAddSearchResultsToGlobalSearch(boolean value) {
            if (value) throw new UnsupportedOperationException("The bridge has no global search results host");
            return this;
        }

        public Builder addPrimarySearchActions(AnAction... actions) { searchActions.addAll(actions); return this; }
        public Builder addExtraSearchActions(AnAction... actions) { return addPrimarySearchActions(actions); }
        public Builder addSecondarySearchActions(AnAction... actions) { return addPrimarySearchActions(actions); }
        public Builder addSearchFieldActions(AnAction... actions) { return addPrimarySearchActions(actions); }
        public Builder addPrimaryReplaceActions(AnAction... actions) { replaceActions.addAll(actions); return this; }
        public Builder addExtraReplaceAction(AnAction... actions) { return addPrimaryReplaceActions(actions); }
        public Builder addReplaceFieldActions(AnAction... actions) { return addPrimaryReplaceActions(actions); }
        public SearchReplaceComponent build() { return new SearchReplaceComponent(this); }
    }

    private final class TextSession implements SearchSession {
        private final JTextComponent editor;
        private final FindManager manager = project == null ? new FindManager() : FindManager.getInstance(project);
        private final FindModel model = new FindModel();
        private boolean matches;
        private FindResult current;

        TextSession(JTextComponent editor) { this.editor = editor; }
        @Override public FindModel getFindModel() { return model; }
        @Override public SearchReplaceComponent getComponent() { return SearchReplaceComponent.this; }
        @Override public boolean hasMatches() { return matches; }
        @Override public void searchForward() { navigate(true, true); }
        @Override public void searchBackward() { navigate(false, true); }
        @Override public void close() { setVisible(false); editor.requestFocusInWindow(); }

        void refresh() {
            current = null;
            navigate(true, false);
        }

        private void navigate(boolean forward, boolean advance) {
            var query = model.clone();
            query.setForward(forward);
            String text = editor.getText();
            int position = forward && advance ? editor.getSelectionEnd() : editor.getSelectionStart();
            if (forward && advance && current != null
                    && current.getStartOffset() == position && current.getEndOffset() == position) {
                position++;
            }
            if (position > text.length()) position = 0;
            try {
                var result = manager.findString(text, position, query);
                if (!result.isStringFound())
                    result = manager.findString(text, forward ? 0 : text.length(), query);
                current = result.isStringFound() ? result : null;
                matches = current != null;
                setRegularBackground();
                if (matches) {
                    editor.select(current.getStartOffset(), current.getEndOffset());
                    setStatusText("Match");
                } else if (query.hasStringToFind()) {
                    setNotFoundBackground();
                    setStatusText(query.isRegularExpressions() && query.compileRegExp() == null
                            ? "Invalid regular expression" : "No matches");
                } else {
                    setStatusText("");
                }
            } catch (ProcessCanceledException timeout) {
                current = null;
                matches = false;
                setNotFoundBackground();
                setStatusText("Search timed out");
            }
            updateActions();
        }

        void replaceSelection() {
            if (!editor.isEnabled() || !editor.isEditable()) return;
            String text = editor.getText();
            int start = editor.getSelectionStart(), end = editor.getSelectionEnd();
            var query = model.clone();
            query.setForward(true);
            try {
                var found = manager.findString(text, start, query);
                if (!found.isStringFound() || found.getStartOffset() != start || found.getEndOffset() != end) return;
                String value = manager.getStringToReplace(text.substring(start, end), query, start, text);
                if (value == null) return;
                editor.replaceSelection(value);
                searchForward();
            } catch (FindManager.MalformedReplacementStringException | ProcessCanceledException error) {
                setNotFoundBackground();
                setStatusText(error instanceof ProcessCanceledException ? "Search timed out" : error.getMessage());
            }
        }
    }
}
