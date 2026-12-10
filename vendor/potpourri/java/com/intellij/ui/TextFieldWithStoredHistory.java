package com.intellij.ui;

import com.intellij.ide.util.PropertiesComponent;
import java.util.Arrays;

public class TextFieldWithStoredHistory extends TextFieldWithHistory {
    private final String key;

    public TextFieldWithStoredHistory(String key) { this(key, true); }

    public TextFieldWithStoredHistory(String key, boolean load) {
        this.key = java.util.Objects.requireNonNull(key);
        if (load) reset();
    }

    @Override public void addCurrentTextToHistory() {
        super.addCurrentTextToHistory();
        PropertiesComponent.getInstance().setValue(key, String.join("\n", getHistory()));
    }

    public void reset() {
        var stored = PropertiesComponent.getInstance().getValue(key, "");
        setHistory(Arrays.stream(stored.split("\n")).filter(line -> !line.isBlank()).toList());
    }
}
