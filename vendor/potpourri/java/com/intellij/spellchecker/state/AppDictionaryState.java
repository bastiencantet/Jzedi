package com.intellij.spellchecker.state;

import com.intellij.openapi.Disposable;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.spellchecker.dictionary.EditableDictionary;
import com.intellij.spellchecker.dictionary.UserDictionary;
import com.intellij.util.EventDispatcher;

public final class AppDictionaryState extends DictionaryState {
    public static final String DEFAULT_NAME = "cached";
    private final EventDispatcher<DictionaryStateListener> listeners = EventDispatcher.create(DictionaryStateListener.class);

    public AppDictionaryState() { this(new UserDictionary(DEFAULT_NAME)); }
    public AppDictionaryState(EditableDictionary dictionary) { super(dictionary); }

    public static AppDictionaryState getInstance() {
        return ApplicationManager.getApplication().getService(AppDictionaryState.class);
    }

    @Override public void loadState(DictionaryState state) {
        super.loadState(state);
        listeners.getMulticaster().dictChanged(getDictionary());
    }

    public void addAppDictListener(DictionaryStateListener listener, Disposable parent) {
        listeners.addListener(listener, parent);
    }
}
