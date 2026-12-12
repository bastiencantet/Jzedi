package com.intellij.psi.tree;

import com.intellij.lang.Language;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;

public class IElementType {
    public static final short FIRST_TOKEN_INDEX = 1;
    private static final int MAX_INDEXED_TYPES = 15_000;
    private static final List<WeakReference<IElementType>> registry = new ArrayList<>();
    private final String kind;
    private final Language language;
    private final short index;

    public IElementType(String kind) { this(kind, null, false); }
    public IElementType(String kind, Language language) { this(kind, language, true); }

    protected IElementType(String kind, Language language, boolean register) {
        if (kind == null) throw new IllegalArgumentException("Expected a debug name");
        this.kind = kind;
        this.language = language == null ? Language.ANY : language;
        if (register) {
            synchronized (registry) {
                if (registry.size() >= MAX_INDEXED_TYPES) {
                    throw new IllegalStateException("Too many indexed element types");
                }
                index = (short)(FIRST_TOKEN_INDEX + registry.size());
                registry.add(new WeakReference<>(this));
            }
        } else {
            index = -1;
        }
    }

    public static IElementType find(short index) {
        synchronized (registry) {
            int position = index - FIRST_TOKEN_INDEX;
            if (position >= 0 && position < registry.size()) {
                IElementType type = registry.get(position).get();
                if (type != null) return type;
            }
        }
        throw new IndexOutOfBoundsException("No live element type at index " + index);
    }

    public final short getIndex() { return index; }
    public final Language getLanguage() { return language; }
    @Override public String toString() { return kind; }
}
