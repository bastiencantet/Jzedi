package com.intellij.openapi.actionSystem;

import java.awt.BorderLayout;
import java.util.Objects;
import javax.swing.JComponent;
import javax.swing.JPanel;

@FunctionalInterface
public interface UiDataProvider {
    Companion Companion = new Companion();

    void uiDataSnapshot(DataSink sink);

    static JComponent wrapComponent(JComponent component, UiDataProvider provider) {
        return Companion.wrapComponent(component, provider);
    }

    final class Companion {
        private Companion() {}

        public JComponent wrapComponent(JComponent component, UiDataProvider provider) {
            Objects.requireNonNull(component);
            Objects.requireNonNull(provider);
            class DataPanel extends JPanel implements UiDataProvider {
                DataPanel() {
                    super(new BorderLayout());
                    add(component, BorderLayout.CENTER);
                    setOpaque(component.isOpaque());
                }

                @Override public void uiDataSnapshot(DataSink sink) {
                    provider.uiDataSnapshot(sink);
                }
            }
            return new DataPanel();
        }
    }
}
