package com.intellij.lang.injection;

import com.intellij.injected.editor.DocumentWindow;
import com.intellij.lang.Language;
import com.intellij.openapi.Disposable;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.Disposer;
import com.intellij.openapi.util.Key;
import com.intellij.openapi.util.Pair;
import com.intellij.openapi.util.TextRange;
import com.intellij.psi.FileViewProvider;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiFileFactory;
import com.intellij.psi.PsiLanguageInjectionHost;
import com.intellij.util.LocalTimeCounter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

final class ScopedInjectionManager extends InjectedLanguageManager implements Disposable {
    private static final int CACHED_FILES = 32;
    private static final int CACHED_CONTEXTS = 2_048;
    private static final int MAX_FRAGMENT_SIZE = 1_048_576;
    private static final Key<Fragment> FRAGMENT = Key.create("bridge.injected.fragment");

    private final Project project;
    private final ClassLoader loader = potpourri.WindowPool.pluginCallerLoader();
    private final ApplicationManager owner = (ApplicationManager) ApplicationManager.getApplication();
    private final List<Registration> injectors = new ArrayList<>();
    private final Map<PsiFile, Cache> cache = new LinkedHashMap<>();
    private boolean disposed;

    private record Registration(MultiHostInjector injector, Runnable disconnect) {}
    private record Fragment(PsiFile file, PsiFile hostFile, InjectionWindow window) {}
    private static final class Cache {
        final Map<PsiElement, List<Fragment>> contexts = new IdentityHashMap<>();
        volatile boolean active = true;
        void invalidate() {
            active = false;
            contexts.clear();
        }
    }

    private ScopedInjectionManager(Project project) { this.project = project; }

    private boolean owns() {
        return !disposed && !owner.isDisposed() && !project.isDisposed() && potpourri.WindowPool.pluginCallerLoader() == loader;
    }

    private boolean belongs(PsiElement element) { return owns() && element != null && element.getProject() == project; }

    @Override public synchronized void registerMultiHostInjector(MultiHostInjector injector, Disposable parent) {
        if (!owns()) throw new IllegalStateException("The injection manager belongs to a closed or different worker");
        Objects.requireNonNull(injector);
        var disconnect = Disposer.registerWithDisposal(parent, () -> unregistered(injector));
        injectors.add(new Registration(injector, disconnect));
        invalidate();
    }

    private synchronized void unregistered(MultiHostInjector injector) {
        injectors.removeIf(entry -> entry.injector == injector);
        invalidate();
    }

    private void invalidate() {
        cache.values().forEach(Cache::invalidate);
        cache.clear();
    }

    private Fragment fragment(PsiElement element) {
        if (!belongs(element)) return null;
        var file = element.getContainingFile();
        var result = file == null ? null : file.getUserData(FRAGMENT);
        return result != null && result.window.isValid() ? result : null;
    }

    private PsiFile currentHostFile(FileViewProvider provider) {
        return provider == null ? null : provider.getPsi(provider.getBaseLanguage());
    }

    @Override public PsiLanguageInjectionHost getInjectionHost(FileViewProvider provider) {
        return getInjectionHost(currentHostFile(provider));
    }

    @Override public PsiLanguageInjectionHost getInjectionHost(PsiElement element) {
        var injected = fragment(element);
        return injected == null ? null : injected.window.places().get(0).getHost();
    }

    @Override public boolean isInjectedViewProvider(FileViewProvider provider) { return fragment(currentHostFile(provider)) != null; }

    @Override public PsiFile getTopLevelFile(PsiElement element) {
        if (!belongs(element)) return null;
        var file = element.getContainingFile();
        var source = fragment(file);
        while (source != null) {
            file = source.hostFile;
            source = fragment(file);
        }
        return file;
    }

    @Override public TextRange injectedToHost(PsiElement element, TextRange range) {
        var source = fragment(element);
        return source == null ? range : source.window.injectedToHost(range);
    }

    @Override public int injectedToHost(PsiElement element, int offset) { return injectedToHost(element, offset, true); }

    @Override public int injectedToHost(PsiElement element, int offset, boolean minHostOffset) {
        var source = fragment(element);
        return source == null ? offset : source.window.injectedToHost(offset, minHostOffset);
    }

    @Override public String getUnescapedText(PsiElement element) { return element.getText(); }

    @Override public List<TextRange> intersectWithAllEditableFragments(PsiFile file, TextRange range) {
        var source = fragment(file);
        if (source == null) return List.of(range);
        return source.window.places().stream().map(InjectionWindow.Place::payload)
                .filter(range::intersectsStrict).map(range::intersection).toList();
    }

    @Override public boolean shouldInspectionsBeLenient(PsiElement element) {
        var source = fragment(element);
        return source != null && Boolean.TRUE.equals(source.file.getUserData(LENIENT_INSPECTIONS));
    }

    @Override public boolean isFrankensteinInjection(PsiElement element) {
        var source = fragment(element);
        return source != null && Boolean.TRUE.equals(source.file.getUserData(FRANKENSTEIN_INJECTION));
    }

    @Override public List<TextRange> getNonEditableFragments(DocumentWindow window) {
        return window instanceof InjectionWindow local ? local.nonEditable() : List.of();
    }

    @Override public DocumentWindow freezeWindow(DocumentWindow window) {
        return window instanceof InjectionWindow local ? local.snapshot() : window;
    }

    @Override public List<Pair<PsiElement, TextRange>> getInjectedPsiFiles(PsiElement host) {
        if (!belongs(host)) return null;
        var file = host.getContainingFile();
        if (file == null) return null;
        var files = new ArrayList<Pair<PsiElement, TextRange>>();
        enumerateEx(host, file, true, (injected, places) -> {
            for (var place : places) {
                if (host == place.getHost()) files.add(Pair.create(injected, place.getRangeInsideHost()));
            }
        });
        return files.isEmpty() ? null : List.copyOf(files);
    }

    @Override public void enumerate(PsiElement context, PsiLanguageInjectionHost.InjectedPsiVisitor visitor) {
        if (belongs(context)) enumerateEx(context, context.getContainingFile(), true, visitor);
    }

    @Override public void enumerateEx(PsiElement context, PsiFile file, boolean probeUp,
            PsiLanguageInjectionHost.InjectedPsiVisitor visitor) {
        if (!belongs(context) || !belongs(file) || !file.isValid() || file != context.getContainingFile()) return;
        var emitted = Collections.newSetFromMap(new IdentityHashMap<PsiFile, Boolean>());
        for (var candidate = context; candidate != null; candidate = probeUp ? candidate.getParent() : null) {
            for (var injection : discover(candidate, file)) {
                if (injection.window.isValid() && emitted.add(injection.file)) visitor.visit(injection.file, injection.window.places());
            }
        }
        for (var injection : cached(file)) {
            if (injection.window.places().stream().anyMatch(place -> place.getHost() == context)
                    && emitted.add(injection.file)) visitor.visit(injection.file, injection.window.places());
        }
    }

    @Override public PsiElement findInjectedElementAt(PsiFile file, int hostOffset) {
        if (!belongs(file) || !file.isValid() || hostOffset < 0 || hostOffset >= file.getTextLength()) return null;
        for (var context = file.findElementAt(hostOffset); context != null; context = context.getParent()) discover(context, file);
        for (var injection : cached(file)) {
            var range = injection.window.getHostRange(hostOffset);
            if (range == null || !range.containsOffset(hostOffset)) continue;
            var element = injection.file.findElementAt(injection.window.hostToInjected(hostOffset));
            if (element != null) return element;
        }
        return null;
    }

    @Override public synchronized void dropFileCaches(PsiFile file) {
        if (!belongs(file)) return;
        var previous = cache.remove(file);
        if (previous != null) previous.invalidate();
    }

    @Override public List<DocumentWindow> getCachedInjectedDocumentsInRange(PsiFile file, TextRange range) {
        var result = new ArrayList<DocumentWindow>();
        for (var injection : cached(file)) {
            for (var host : injection.window.getHostRanges()) {
                if (range.intersects(host)) { result.add(injection.window); break; }
            }
        }
        return List.copyOf(result);
    }

    @Override public synchronized boolean mightHaveInjectedFragmentAtOffset(Document doc, int offset) {
        if (!owns() || offset < 0 || offset > doc.getTextLength()) return false;
        for (var file : List.copyOf(cache.keySet())) {
            for (var fragment : cached(file)) {
                if (fragment.window.getDelegate() == doc && fragment.window.getHostRange(offset) != null) return true;
            }
        }
        return false;
    }

    private synchronized List<Fragment> cached(PsiFile file) {
        if (!belongs(file) || !file.isValid()) return List.of();
        var state = cache.get(file);
        return state == null ? List.of() : state.contexts.values().stream().flatMap(List::stream)
                .filter(fragment -> fragment.window.isValid()).toList();
    }

    private synchronized List<Fragment> discover(PsiElement context, PsiFile file) {
        if (!context.isValid() || !file.isValid() || !owns()) return List.of();
        var activeInjectors = activeInjectors();
        if (activeInjectors.isEmpty()) return List.of();
        var state = cache.get(file);
        if (state == null) {
            cache.entrySet().removeIf(entry -> {
                if (entry.getKey().isValid()) return false;
                entry.getValue().invalidate();
                return true;
            });
            if (cache.size() >= CACHED_FILES) {
                var entries = cache.entrySet().iterator();
                entries.next().getValue().invalidate();
                entries.remove();
            }
            state = new Cache();
            cache.put(file, state);
        }
        var previous = state.contexts.get(context);
        if (previous != null) return previous;
        if (state.contexts.size() >= CACHED_CONTEXTS) return List.of();
        state.contexts.put(context, List.of());
        var found = new ArrayList<Fragment>();
        try {
            for (var injector : activeInjectors) {
                if (injector.elementsToInjectIn().stream().noneMatch(type -> type.isInstance(context))) continue;
                var registrar = new Registrar(file, state, found);
                injector.getLanguagesToInject(registrar, context);
                if (registrar.language != null) throw new IllegalStateException("Injection has no doneInjecting call");
            }
        } catch (RuntimeException | Error failure) {
            for (var fragment : found) fragment.window.places().forEach(InjectionWindow.Place::dispose);
            state.contexts.remove(context);
            throw failure;
        }
        var result = List.copyOf(found);
        if (state.active) state.contexts.put(context, result);
        return result;
    }

    private List<MultiHostInjector> activeInjectors() {
        var result = new ArrayList<MultiHostInjector>();
        for (String name : owner.declaredImplementations("@com.intellij.multiHostInjector:")) {
            try {
                var implementation = Class.forName(name, false, loader).asSubclass(MultiHostInjector.class);
                result.add(project.getService(implementation));
            } catch (ClassNotFoundException | ClassCastException failure) {
                throw new IllegalStateException("Cannot resolve multi-host language injector " + name, failure);
            }
        }
        for (var registration : injectors) if (!result.contains(registration.injector)) result.add(registration.injector);
        return result;
    }

    @Override public synchronized void dispose() {
        if (disposed) return;
        disposed = true;
        var registrations = List.copyOf(injectors);
        injectors.clear();
        invalidate();
        registrations.forEach(entry -> entry.disconnect.run());
    }

    private final class Registrar implements MultiHostRegistrar {
        private final PsiFile hostFile;
        private final Cache state;
        private final List<Fragment> results;
        private final List<InjectionWindow.Place> places = new ArrayList<>();
        private final Map<Key<?>, Object> metadata = new LinkedHashMap<>();
        private final StringBuilder text = new StringBuilder();
        private Language language;
        private String fileExtension;

        Registrar(PsiFile hostFile, Cache state, List<Fragment> results) {
            this.hostFile = hostFile;
            this.state = state;
            this.results = results;
        }

        @Override public MultiHostRegistrar startInjecting(Language language) { return startInjecting(language, null); }
        @Override public MultiHostRegistrar startInjecting(Language selected, String extension) {
            if (language != null) throw new IllegalStateException("An injection is already being built");
            language = Objects.requireNonNull(selected);
            fileExtension = extension;
            return this;
        }

        @Override public MultiHostRegistrar addPlace(String prefix, String suffix, PsiLanguageInjectionHost host, TextRange range) {
            requireActive();
            if (!belongs(host) || host.getContainingFile() != hostFile || !host.isValidHost())
                throw new IllegalArgumentException("The injection host is stale or belongs to a different file");
            var escaper = host.createLiteralTextEscaper();
            if (!escaper.getRelevantTextRange().contains(range)) throw new IllegalArgumentException("Injection range leaves the host");
            var decoded = new StringBuilder();
            if (!escaper.decode(range, decoded)) throw new IllegalArgumentException("The injection host cannot decode the selected range");
            String before = Objects.toString(prefix, "");
            String after = Objects.toString(suffix, "");
            if ((long)text.length() + before.length() + after.length() + decoded.length() > MAX_FRAGMENT_SIZE)
                throw new IllegalArgumentException("Injected content exceeds bridge limits");

            int[] offsets = new int[decoded.length() + 1];
            int previous = range.getStartOffset();
            for (int i = 0; i < offsets.length; i++) {
                int offset = escaper.getOffsetInHost(i, range);
                if (!range.contains(offset) || offset < previous)
                    throw new IllegalArgumentException("The escaper returned an invalid host offset");
                previous = offset;
                offsets[i] = host.getTextRange().getStartOffset() + offset;
            }
            int start = text.length();
            text.append(before).append(decoded).append(after);
            places.add(new InjectionWindow.Place(host, range, new TextRange(start, text.length()),
                    before, after, offsets, escaper.isOneLine()));
            return this;
        }

        @Override public <T> MultiHostRegistrar putInjectedFileUserData(Key<T> key, T value) {
            requireActive();
            metadata.put(key, value);
            return this;
        }

        private void requireActive() {
            if (language == null) throw new IllegalStateException("Call startInjecting before adding fragment data");
        }

        @Override public void doneInjecting() {
            requireActive();
            if (places.isEmpty()) throw new IllegalStateException("The injection has no host fragments");
            var delegate = hostFile.getFileDocument();
            var type = language.getAssociatedFileType();
            if (type == null) throw new UnsupportedOperationException("The injected language has no registered text file type");
            var retained = List.copyOf(places);
            String filename = "injected." + (fileExtension == null ? type.getDefaultExtension() : fileExtension);
            if (delegate == null || !hostFile.isValid()) throw new IllegalStateException("Injection requires a current host document");
            var window = new InjectionWindow(delegate, text.toString(), retained, LocalTimeCounter.currentTime(),
                    () -> state.active && hostFile.isValid() && retained.stream().allMatch(InjectionWindow.Place::isValid));
            var psi = PsiFileFactory.createReadOnlyFragment(project, filename, type, window, window::isValid);
            var fragment = new Fragment(psi, hostFile, window);
            psi.putUserData(FRAGMENT, fragment);
            for (var entry : metadata.entrySet()) put(psi, entry.getKey(), entry.getValue());
            results.add(fragment);
            places.clear();
            metadata.clear();
            text.setLength(0);
            language = null;
            fileExtension = null;
        }

        @SuppressWarnings("unchecked")
        private <T> void put(PsiFile file, Key<T> key, Object value) { file.putUserData(key, (T)value); }
    }
}
