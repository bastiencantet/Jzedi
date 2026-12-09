package com.intellij.ui.content;
import javax.swing.JComponent;
import com.intellij.openapi.util.Key;
import java.util.concurrent.ConcurrentHashMap;

public interface ContentFactory {
    static ContentFactory getInstance() {
        return (component, title, lockable) -> new Content() {
            private final ConcurrentHashMap<Key<?>, Object> data = new ConcurrentHashMap<>();
            @SuppressWarnings("unchecked")
            public <T> T getUserData(Key<T> key) { return (T) data.get(key); }
            public <T> void putUserData(Key<T> key, T value) {
                if (value == null) data.remove(key);
                else data.put(key, value);
            }
            public JComponent getComponent() { return component; }
            public String getDisplayName() { return title; }
        };
    }
    Content createContent(JComponent component, String title, boolean lockable);
}
