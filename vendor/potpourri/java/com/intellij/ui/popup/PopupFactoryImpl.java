package com.intellij.ui.popup;

import com.intellij.openapi.actionSystem.ActionGroup;
import com.intellij.openapi.actionSystem.ActionUiKind;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.DataContext;
import com.intellij.openapi.actionSystem.Presentation;
import com.intellij.openapi.actionSystem.Separator;
import com.intellij.openapi.actionSystem.ex.ActionUtil;
import com.intellij.openapi.actionSystem.impl.PresentationFactory;
import com.intellij.openapi.ui.popup.JBPopupFactory;
import com.intellij.openapi.ui.popup.ListPopupStep;
import com.intellij.openapi.ui.popup.ListSeparator;
import com.intellij.openapi.ui.popup.PopupStep;
import com.intellij.openapi.ui.popup.util.BaseListPopupStep;
import com.intellij.openapi.util.Condition;
import com.intellij.ui.popup.list.ListPopupImpl;
import java.awt.event.InputEvent;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import javax.swing.Icon;

public final class PopupFactoryImpl {
    private PopupFactoryImpl() {}

    public static final class ActionItem {
        private final AnAction action;
        private final Presentation presentation;

        ActionItem(AnAction action, Presentation presentation) { this.action = action; this.presentation = presentation; }
        public AnAction getAction() { return action; }
        @Override public String toString() { return presentation.getText(); }
    }

    public static class ActionGroupPopup extends ListPopupImpl<ActionItem> {
        private final String title;
        private final ActionGroup group;
        private final DataContext context;
        private final String place;
        private final boolean showDisabled;
        private final JBPopupFactory.ActionSelectionAid aid;
        private final Runnable onDispose;
        private final Condition<? super AnAction> preselect;
        private InputEvent selectionInput;

        public ActionGroupPopup(WizardPopup parent, String title, ActionGroup group, DataContext context, String place,
                                PresentationFactory factory, ActionPopupOptions options, Runnable onDispose) {
            this(parent, title, group, context, place, factory, options, onDispose, true);
        }

        public ActionGroupPopup(WizardPopup parent, String title, ActionGroup group, DataContext context, String place,
                                PresentationFactory factory, ActionPopupOptions options, Runnable onDispose, boolean showDisabled) {
            this(title, group, context, place, JBPopupFactory.ActionSelectionAid.SPEEDSEARCH, showDisabled, onDispose, null);
        }

        public ActionGroupPopup(String title, ActionGroup group, DataContext context, String place,
                                JBPopupFactory.ActionSelectionAid aid, boolean showDisabled, Runnable onDispose,
                                Condition<? super AnAction> preselect) {
            this.title = title;
            this.group = group;
            this.context = context;
            this.place = place;
            this.aid = aid;
            this.showDisabled = showDisabled;
            this.onDispose = onDispose;
            this.preselect = preselect;
            onCleanup(() -> { if (!isWorkerRetired() && this.onDispose != null) this.onDispose.run(); });
        }

        @Override protected boolean beforeShow() {
            var step = actionStep(group, title, context, place, aid, showDisabled, preselect, () -> selectionInput);
            if (step.getValues().isEmpty()) { dispose(); return false; }
            setListStep(step);
            return super.beforeShow();
        }

        @Override protected boolean select(boolean finalChoice, InputEvent input) {
            var previous = selectionInput;
            selectionInput = input;
            try { return super.select(finalChoice, input); }
            finally { selectionInput = previous; }
        }
    }

    public static ListPopupStep<ActionItem> actionStep(ActionGroup group, String title, DataContext context, String place,
            JBPopupFactory.ActionSelectionAid aid, boolean showDisabled, Condition<? super AnAction> preselect,
            java.util.function.Supplier<InputEvent> input) {
        var root = AnActionEvent.createEvent(group, context, null, place, ActionUiKind.POPUP, null);
        var items = new ArrayList<ActionItem>();
        var separators = new IdentityHashMap<ActionItem, ListSeparator>();
        ListSeparator separator = null;
        int selected = -1;
        for (var action : group.getChildren(root)) {
            if (action instanceof Separator) {
                separator = new ListSeparator(action.getTemplatePresentation().getText());
                continue;
            }
            var event = root.forChild(action);
            action.update(event);
            if (!event.getPresentation().isVisible() || !showDisabled && !event.getPresentation().isEnabled()) continue;
            if (items.size() >= 500) throw new IllegalStateException("Action popup exceeds its display limit");
            var item = new ActionItem(action, event.getPresentation());
            if (selected < 0 && preselect != null && item.presentation.isEnabled() && preselect.value(action)) selected = items.size();
            if (separator != null) separators.put(item, separator);
            separator = null;
            items.add(item);
        }
        var step = new BaseListPopupStep<ActionItem>(title, items) {
            @Override public boolean isSpeedSearchEnabled() { return aid == JBPopupFactory.ActionSelectionAid.SPEEDSEARCH; }
            @Override public boolean isSelectable(ActionItem item) { return item.presentation.isEnabled(); }
            @Override public Icon getIconFor(ActionItem item) { return item.presentation.getIcon(); }
            @Override public ListSeparator getSeparatorAbove(ActionItem item) { return separators.get(item); }
            @Override public boolean hasSubstep(ActionItem item) {
                return item.action instanceof ActionGroup && !item.presentation.isPerformGroup();
            }
            @Override public PopupStep<?> onChosen(ActionItem item, boolean finalChoice) {
                var event = AnActionEvent.createEvent(item.action, context, null, place, ActionUiKind.POPUP, input.get());
                item.action.update(event);
                if (!event.getPresentation().isEnabledAndVisible()) return FINAL_CHOICE;
                if (item.action instanceof ActionGroup subgroup && !event.getPresentation().isPerformGroup()) {
                    return actionStep(subgroup, event.getPresentation().getText(), context, place, aid, showDisabled, null, input);
                }
                return finalChoice ? doFinalStep(() -> ActionUtil.performAction(item.action, event)) : FINAL_CHOICE;
            }
        };
        step.setDefaultOptionIndex(selected < 0 ? 0 : selected);
        return step;
    }
}
