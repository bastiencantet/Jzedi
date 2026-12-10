package com.intellij.ui.popup;

import com.intellij.openapi.actionSystem.ActionGroup;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.DataContext;
import com.intellij.openapi.actionSystem.Presentation;
import com.intellij.openapi.actionSystem.Separator;
import com.intellij.openapi.actionSystem.impl.PresentationFactory;
import com.intellij.openapi.ui.DialogWrapper;
import com.intellij.openapi.ui.popup.ListPopup;
import com.intellij.ui.awt.RelativePoint;
import com.intellij.ui.popup.list.ListPopupImpl;
import java.awt.event.InputEvent;
import javax.swing.DefaultListCellRenderer;
import javax.swing.DefaultListModel;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.ListCellRenderer;

public final class PopupFactoryImpl {
    private PopupFactoryImpl() {}

    public static final class ActionItem {
        private final AnAction action;
        private final Presentation presentation;

        ActionItem(AnAction action, Presentation presentation) {
            this.action = action;
            this.presentation = presentation;
        }

        public AnAction getAction() { return action; }
        @Override public String toString() { return presentation.getText(); }
    }

    public static class ActionGroupPopup extends ListPopupImpl<ActionItem> implements ListPopup {
        private final String title;
        private final ActionGroup group;
        private final DataContext context;
        private final String place;
        private final Runnable onDispose;

        public ActionGroupPopup(WizardPopup parent, String title, ActionGroup group, DataContext context,
                                String place, PresentationFactory factory, ActionPopupOptions options,
                                Runnable onDispose) {
            this.title = title;
            this.group = group;
            this.context = context;
            this.place = place;
            this.onDispose = onDispose;
        }

        protected ListCellRenderer<?> getListElementRenderer() { return new DefaultListCellRenderer(); }

        @Override public void show(RelativePoint anchor) {
            var list = getList();
            var model = new DefaultListModel<ActionItem>();
            var root = AnActionEvent.createFromAnAction(group, null, place, context);
            for (var action : group.getChildren(root)) {
                if (action instanceof Separator) continue;
                var event = root.forChild(action);
                action.update(event);
                if (event.getPresentation().isVisible())
                    model.addElement(new ActionItem(action, event.getPresentation()));
                if (model.getSize() >= 500) throw new IllegalStateException("Action popup exceeds display limits");
            }
            list.setModel(model);
            var labels = new DefaultListCellRenderer();
            list.setCellRenderer((source, item, index, selected, focused) -> {
                var label = (JLabel) labels.getListCellRendererComponent(source, item, index, selected, focused);
                label.setEnabled(item.presentation.isEnabled());
                label.setIcon(item.presentation.getIcon());
                return label;
            });
            var dialog = new DialogWrapper(false) {
                { setTitle(title == null ? "Actions" : title); setOKButtonText("Select"); init(); }
                @Override protected JComponent createCenterPanel() { return list; }
                @Override public boolean isOKActionEnabled() {
                    var item = list.getSelectedValue();
                    return item != null && item.presentation.isEnabled();
                }
            };
            try {
                if (dialog.showAndGet()) handleSelect(true, null);
            } finally {
                if (onDispose != null) onDispose.run();
            }
        }

        public void handleSelect(boolean finalChoice, InputEvent input) {
            var item = getList().getSelectedValue();
            if (!finalChoice || item == null) return;
            var event = AnActionEvent.createFromAnAction(item.action, input, place, context);
            item.action.update(event);
            if (event.getPresentation().isEnabledAndVisible()) item.action.actionPerformed(event);
        }
    }
}
