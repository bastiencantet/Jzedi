package com.intellij.openapi.options.ex;

import com.intellij.openapi.actionSystem.DataKey;
import com.intellij.openapi.options.Configurable;
import com.intellij.openapi.options.ConfigurableGroup;
import com.intellij.openapi.options.ConfigurableWithId;
import com.intellij.openapi.options.SearchableConfigurable;
import com.intellij.openapi.util.ActionCallback;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import org.jetbrains.concurrency.Promise;

public abstract class Settings {
    public static final DataKey<Settings> KEY = DataKey.create("settings.editor");

    private final List<? extends ConfigurableGroup> groups;

    protected Settings(List<? extends ConfigurableGroup> groups) { this.groups = List.copyOf(groups); }

    protected final List<Configurable> pages() {
        var result = new ArrayList<Configurable>();
        var seen = Collections.newSetFromMap(new IdentityHashMap<Configurable, Boolean>());
        for (var group : groups) visit(group.getConfigurables(), seen, result);
        return result;
    }

    private static void visit(Configurable[] pages, Set<Configurable> seen, List<Configurable> result) {
        for (var page : pages) {
            if (page == null || !seen.add(page)) continue;
            result.add(page);
            if (page instanceof Configurable.Composite composite) visit(composite.getConfigurables(), seen, result);
        }
    }

    public final <T extends Configurable> T find(Class<T> type) {
        Objects.requireNonNull(type);
        for (var page : pages()) if (type.isInstance(page)) return type.cast(page);
        return null;
    }
    public final Configurable find(String identifier) {
        Objects.requireNonNull(identifier);
        for (var page : pages()) {
            if (page instanceof ConfigurableWithId named && identifier.equals(named.getId())) return page;
        }
        return null;
    }
    public final ActionCallback select(Configurable page) {
        if (page == null) return ActionCallback.REJECTED;
        var callback = new ActionCallback();
        selectImpl(page).onSuccess(ignored -> callback.setDone()).onError(error -> callback.reject(error.getMessage()));
        return callback;
    }
    public final ActionCallback select(Configurable page, String option) {
        var selection = select(page);
        if (option != null && page instanceof SearchableConfigurable searchable) {
            selection.doWhenDone(() -> {
                var reveal = searchable.enableSearch(option);
                setSearchText(option);
                if (reveal != null) reveal.run();
            });
        }
        return selection;
    }
    public final Configurable getConfigurableWithInitializedUiComponent(String identifier, boolean initialize) {
        var page = find(identifier);
        return page == null ? null : getConfigurableWithInitializedUiComponentImpl(page, initialize);
    }
    public final void checkModified(String identifier) {
        var page = find(identifier);
        if (page != null) checkModifiedImpl(page);
    }
    protected abstract Promise<? super Object> selectImpl(Configurable page);
    protected abstract Configurable getConfigurableWithInitializedUiComponentImpl(Configurable page, boolean initialize);
    protected abstract void checkModifiedImpl(Configurable page);
    protected abstract void setSearchText(String text);
    public void revalidate() {}
    public void reload() {}
}
