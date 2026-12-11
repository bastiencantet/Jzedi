package com.intellij.execution.ui;

import com.intellij.openapi.components.BaseState;
import com.intellij.openapi.components.StoredPropertyBase;
import java.util.List;
import java.util.Objects;

public interface FragmentedSettings {
    List<Option> getSelectedOptions();
    void setSelectedOptions(List<Option> options);

    final class Option extends BaseState {
        private final StoredPropertyBase<String> name = string(null);
        private final StoredPropertyBase<Boolean> visible = property(true);

        public Option() {}

        public Option(String name, boolean visible) {
            setName(Objects.requireNonNull(name, "name"));
            setVisible(visible);
        }

        public String getName() { return name.getValue(this, null); }
        public void setName(String value) { name.setValue(this, null, value); }
        public boolean getVisible() { return visible.getValue(this, null); }
        public void setVisible(boolean value) { visible.setValue(this, null, value); }
    }
}
