package com.intellij.ui;

import com.intellij.openapi.ui.ComboBox;
import java.util.ArrayList;
import java.util.List;
import javax.swing.JTextField;

public class TextFieldWithHistory extends ComboBox<String> {
    private int historySize = 10;

    public TextFieldWithHistory() { setEditable(true); }

    public JTextField getTextEditor() { return (JTextField) getEditor().getEditorComponent(); }
    public String getText() { return getTextEditor().getText(); }
    public void setText(String value) { getEditor().setItem(value); }
    public void setHistorySize(int size) { historySize = Math.max(0, size); }

    public void setHistory(List<String> values) {
        String current = getText();
        removeAllItems();
        values.stream().distinct().limit(historySize).forEach(this::addItem);
        setText(current);
    }

    public List<String> getHistory() {
        var history = new ArrayList<String>(getItemCount());
        for (int i = 0; i < getItemCount(); i++) history.add(getItemAt(i));
        return history;
    }

    public void addCurrentTextToHistory() {
        String current = getText();
        if (current.isBlank()) return;
        var values = new ArrayList<String>();
        values.add(current);
        values.addAll(getHistory());
        setHistory(values);
    }

    public void setTextAndAddToHistory(String text) {
        setText(text);
        addCurrentTextToHistory();
    }

    public void selectText() { getTextEditor().selectAll(); }
}
