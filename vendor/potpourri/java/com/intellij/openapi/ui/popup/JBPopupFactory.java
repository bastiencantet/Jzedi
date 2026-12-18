package com.intellij.openapi.ui.popup;

import com.intellij.openapi.actionSystem.ActionGroup;
import com.intellij.openapi.actionSystem.ActionPlaces;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.CommonDataKeys;
import com.intellij.openapi.actionSystem.DataContext;
import com.intellij.openapi.actionSystem.PlatformCoreDataKeys;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.MessageType;
import com.intellij.openapi.ui.popup.util.BaseListPopupStep;
import com.intellij.openapi.util.Condition;
import com.intellij.ui.awt.RelativePoint;
import com.intellij.ui.popup.PopupFactoryImpl;
import com.intellij.ui.popup.SwingComponentPopupBuilder;
import com.intellij.ui.popup.SwingPopup;
import com.intellij.ui.popup.list.ListPopupImpl;
import java.awt.Color;
import java.awt.Component;
import java.awt.KeyboardFocusManager;
import java.awt.Point;
import java.util.List;
import java.util.function.Function;
import javax.swing.Icon;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JTable;
import javax.swing.ListCellRenderer;
import javax.swing.SwingUtilities;
import javax.swing.event.HyperlinkListener;
import javax.swing.text.BadLocationException;
import javax.swing.text.JTextComponent;

public abstract class JBPopupFactory {
    private static final JBPopupFactory INSTANCE = new JBPopupFactory() {};

    public enum ActionSelectionAid { NUMBERING, ALPHA_NUMBERING, SPEEDSEARCH, MNEMONICS }

    public static JBPopupFactory getInstance() { return INSTANCE; }

    public ComponentPopupBuilder createComponentPopupBuilder(JComponent content, JComponent focus) {
        return new SwingComponentPopupBuilder(content, focus);
    }

    public <T> IPopupChooserBuilder<T> createPopupChooserBuilder(List<? extends T> items) {
        var model = new javax.swing.DefaultListModel<T>();
        model.addAll(items);
        return createListPopupBuilder(new JList<>(model));
    }

    @SuppressWarnings("rawtypes")
    public PopupChooserBuilder createPopupChooserBuilder(JTable table) { return new PopupChooserBuilder<>(table); }
    public <T> PopupChooserBuilder<T> createListPopupBuilder(JList<T> list) { return new PopupChooserBuilder<>(list); }

    public ListPopup createConfirmation(String title, Runnable onYes, int defaultOptionIndex) {
        return createConfirmation(title, "Yes", "No", onYes, defaultOptionIndex);
    }
    public ListPopup createConfirmation(String title, String yes, String no, Runnable onYes, int defaultOptionIndex) {
        return createConfirmation(title, yes, no, onYes, null, defaultOptionIndex);
    }
    public ListPopup createConfirmation(String title, String yes, String no, Runnable onYes, Runnable onNo, int defaultOptionIndex) {
        var step = new BaseListPopupStep<String>(title, yes, no) {
            @Override public PopupStep<?> onChosen(String value, boolean finalChoice) {
                return doFinalStep(getValues().indexOf(value) == 0 ? onYes : onNo);
            }
            @Override public void canceled() { if (onNo != null) onNo.run(); }
        };
        step.setDefaultOptionIndex(defaultOptionIndex);
        return createListPopup(step);
    }

    public ListPopup createListPopup(ListPopupStep<?> step) { return new ListPopupImpl<>(step); }
    public ListPopup createListPopup(ListPopupStep<?> step, int maxRows) {
        var result = new ListPopupImpl<>(step);
        result.setMaxRowCount(maxRows);
        return result;
    }
    @SuppressWarnings({"rawtypes", "unchecked"})
    public ListPopup createListPopup(Project project, ListPopupStep step,
                                     Function<? super ListCellRenderer, ? extends ListCellRenderer> wrapper) {
        var result = new ListPopupImpl<Object>(project, step);
        if (wrapper != null) result.setRendererWrapper(renderer -> wrapper.apply(renderer));
        return result;
    }

    public ListPopup createActionGroupPopup(String title, ActionGroup group, DataContext context,
                                             ActionSelectionAid selectionAid, boolean showDisabled) {
        return createActionGroupPopup(title, group, context, selectionAid, showDisabled, ActionPlaces.getPopupPlace(null));
    }
    public ListPopup createActionGroupPopup(String title, ActionGroup group, DataContext context,
                                             ActionSelectionAid selectionAid, boolean showDisabled, String place) {
        return createActionGroupPopup(title, group, context, selectionAid, showDisabled, null, 10, null, place);
    }
    public ListPopup createActionGroupPopup(String title, ActionGroup group, DataContext context,
            ActionSelectionAid aid, boolean showDisabled, Runnable onDispose, int maxRows) {
        return createActionGroupPopup(title, group, context, aid, showDisabled, onDispose, maxRows, null, ActionPlaces.getPopupPlace(null));
    }
    public ListPopup createActionGroupPopup(String title, ActionGroup group, DataContext context,
            boolean showNumbers, Runnable onDispose, int maxRows) {
        return createActionGroupPopup(title, group, context, showNumbers ? ActionSelectionAid.NUMBERING : ActionSelectionAid.SPEEDSEARCH,
                false, onDispose, maxRows);
    }
    public ListPopup createActionGroupPopup(String title, ActionGroup group, DataContext context,
            ActionSelectionAid aid, boolean showDisabled, Runnable onDispose, int maxRows, Condition<? super AnAction> preselect, String place) {
        var popup = new PopupFactoryImpl.ActionGroupPopup(title, group, context, place, aid, showDisabled, onDispose, preselect);
        if (maxRows > 0) popup.setMaxRowCount(maxRows);
        return popup;
    }
    public ListPopup createActionGroupPopup(String title, ActionGroup group, DataContext context,
            boolean showNumbers, boolean alpha, boolean showDisabled, Runnable onDispose, int maxRows,
            Condition<? super AnAction> preselect) {
        var aid = showNumbers ? alpha ? ActionSelectionAid.ALPHA_NUMBERING : ActionSelectionAid.NUMBERING : ActionSelectionAid.SPEEDSEARCH;
        return createActionGroupPopup(title, group, context, aid, showDisabled, onDispose, maxRows, preselect, ActionPlaces.getPopupPlace(null));
    }

    public ListPopupStep<?> createActionsStep(ActionGroup group, DataContext context, boolean showNumbers,
            boolean showDisabled, String place, Component owner, boolean honorMnemonics, int defaultIndex, boolean autoSelection) {
        return createActionsStep(group, context, group.getTemplatePresentation().getText(), showNumbers, showDisabled,
                place, owner, honorMnemonics, defaultIndex, autoSelection);
    }
    public ListPopupStep<?> createActionsStep(ActionGroup group, DataContext context, String title, boolean showNumbers,
            boolean showDisabled, String place, Component owner, boolean honorMnemonics, int defaultIndex, boolean autoSelection) {
        var aid = showNumbers ? ActionSelectionAid.NUMBERING : honorMnemonics ? ActionSelectionAid.MNEMONICS : ActionSelectionAid.SPEEDSEARCH;
        var step = PopupFactoryImpl.actionStep(group, title, context, place, aid, showDisabled, null, () -> null);
        if (step instanceof BaseListPopupStep<?> base) base.setDefaultOptionIndex(defaultIndex);
        return step;
    }

    public RelativePoint guessBestPopupLocation(AnAction action, AnActionEvent event) {
        var input = event.getInputEvent();
        if (input instanceof java.awt.event.MouseEvent mouse) return new RelativePoint(mouse);
        return guessBestPopupLocation(event.getDataContext());
    }
    public RelativePoint guessBestPopupLocation(DataContext context) {
        var editor = context.getData(CommonDataKeys.EDITOR);
        if (editor != null) return guessBestPopupLocation(editor);
        var anchor = context.getData(PlatformCoreDataKeys.CONTEXT_COMPONENT);
        if (anchor == null) anchor = KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner();
        return anchor == null ? new RelativePoint(new Point())
                : new RelativePoint(anchor, new Point(anchor.getWidth() / 2, anchor.getHeight() / 2));
    }
    public RelativePoint guessBestPopupLocation(JComponent component) {
        return new RelativePoint(component, new Point(component.getWidth() / 2, component.getHeight() / 2));
    }
    public RelativePoint guessBestPopupLocation(Editor editor) {
        var component = editor.getContentComponent();
        if (component instanceof JTextComponent text) {
            try {
                var bounds = text.modelToView2D(editor.getCaretModel().getOffset());
                if (bounds != null) return new RelativePoint(text, new Point((int) bounds.getX(), (int) Math.ceil(bounds.getMaxY())));
            } catch (BadLocationException ignored) {
                // The editor document and its Swing view can change independently.
            }
        }
        return guessBestPopupLocation(component);
    }
    public boolean isBestPopupLocationVisible(Editor editor) {
        var relative = guessBestPopupLocation(editor);
        return relative.getComponent() instanceof JComponent component && component.getVisibleRect().contains(relative.getPoint());
    }
    public Point getCenterOf(JComponent container, JComponent content) {
        var size = content.getPreferredSize();
        return new Point((container.getWidth() - size.width) / 2, (container.getHeight() - size.height) / 2);
    }
    public List<JBPopup> getChildPopups(Component owner) {
        return SwingPopup.visiblePopups().stream().filter(popup -> popup.getOwner() != null
                && (popup.getOwner() == owner || SwingUtilities.isDescendingFrom(popup.getOwner(), owner))).toList();
    }
    public boolean isPopupActive() { return !SwingPopup.visiblePopups().isEmpty(); }
    public JBPopup getChildFocusedPopup(Component owner) { return getChildPopups(owner).stream().filter(JBPopup::isFocused).findFirst().orElse(null); }
    public boolean isChildPopupFocused(Component owner) { return getChildFocusedPopup(owner) != null; }
    public JBPopup createMessage(String message) { return createComponentPopupBuilder(new JLabel(message), null).createPopup(); }

    public BalloonBuilder createBalloonBuilder(JComponent content) { return new com.intellij.ui.popup.SwingBalloonBuilder(content); }
    public BalloonBuilder createDialogBalloonBuilder(JComponent content, String title) {
        return createBalloonBuilder(content).setTitle(title).setDialogMode(true);
    }
    public BalloonBuilder createHtmlTextBalloonBuilder(String text, Icon icon, Color fill, HyperlinkListener listener) {
        return createHtmlTextBalloonBuilder(text, icon, fill, null, listener);
    }
    public BalloonBuilder createHtmlTextBalloonBuilder(String text, Icon icon, Color fill, Color border, HyperlinkListener listener) {
        return com.intellij.ui.popup.SwingBalloonBuilder.forHtml(text, icon, fill, border, listener);
    }
    public BalloonBuilder createHtmlTextBalloonBuilder(String text, MessageType type, HyperlinkListener listener) {
        return createHtmlTextBalloonBuilder(text, type.getDefaultIcon(), type.getPopupBackground(), type.getBorderColor(), listener);
    }
    public Balloon getParentBalloonFor(Component component) {
        for (var current = component; current != null; current = current.getParent()) {
            if (current instanceof JComponent item
                    && item.getClientProperty(com.intellij.ui.popup.SwingBalloonBuilder.BALLOON_PROPERTY) instanceof Balloon balloon) return balloon;
        }
        return null;
    }
}
