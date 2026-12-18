package com.intellij.ide.ui;

import com.intellij.openapi.Disposable;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.components.PersistentStateComponentWithModificationTracker;
import com.intellij.openapi.components.State;
import com.intellij.openapi.components.Storage;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.util.Objects;
import javax.swing.JComponent;
import javax.swing.UIManager;
import kotlin.jvm.internal.DefaultConstructorMarker;

@State(name = "UISettings", storages = @Storage("ui.lnf.xml"))
public final class UISettings implements PersistentStateComponentWithModificationTracker<UISettingsState> {
    public static final Companion Companion = new Companion(null);
    public static final int TABS_NONE = 0;
    public static final int ANIMATION_DURATION = 300;

    private final ApplicationManager application = (ApplicationManager)ApplicationManager.getApplication();
    private final Runnable changed = potpourri.WindowPool.uiChangeNotifier();
    private volatile UISettingsState state = new UISettingsState();

    public int EDITOR_TAB_LIMIT = state.getEditorTabLimit();
    private volatile String fontFace;
    private volatile float fontSize;
    private volatile float fontScale = 1f;
    private volatile float ideScale = 1f;
    private volatile float presentationModeIdeScale = 1.75f;
    private volatile AntialiasingType ideAAType = AntialiasingType.GREYSCALE;
    private volatile AntialiasingType editorAAType = AntialiasingType.GREYSCALE;

    private static final class Shadow {
        final UISettings settings = new UISettings();
    }

    public static UISettings getInstance() { return Companion.getInstance(); }
    public static UISettings getInstanceOrNull() { return Companion.getInstanceOrNull(); }
    public static UISettings getShadowInstance() { return Companion.getShadowInstance(); }

    @Override public UISettingsState getState() { return state; }
    @Override public void loadState(UISettingsState value) {
        state = Objects.requireNonNull(value).copy();
        EDITOR_TAB_LIMIT = state.getEditorTabLimit();
    }
    @Override public long getStateModificationCount() { return state.getModificationCount(); }

    public void addUISettingsListener(UISettingsListener listener, Disposable parent) {
        application.getMessageBus().connect(parent).subscribe(UISettingsListener.TOPIC, listener);
    }
    public void fireUISettingsChanged() {
        var owner = (ApplicationManager)ApplicationManager.getApplication();
        if (owner != application || owner.isDisposed()) return;
        state.incrementModificationCount();
        owner.getMessageBus().syncPublisher(UISettingsListener.TOPIC).uiSettingsChanged(this);
        changed.run();
    }

    public int getEditorTabLimit() { return EDITOR_TAB_LIMIT; }
    public void setEditorTabLimit(int value) { EDITOR_TAB_LIMIT = value; state.setEditorTabLimit(value); }
    public boolean getUseContrastScrollbars() { return state.getUseContrastScrollBars(); }
    public void setUseContrastScrollbars(boolean value) { state.setUseContrastScrollBars(value); }
    public boolean getCompactMode() { return getUiDensity() == UIDensity.COMPACT; }
    public void setCompactMode(boolean value) { setUiDensity(value ? UIDensity.COMPACT : UIDensity.DEFAULT); }

    public boolean getCycleScrolling() {
        String declared = application.declaredValue("@advancedSetting:ide.cycle.scrolling");
        return declared == null || Boolean.parseBoolean(declared);
    }

    private static Font defaultFont() {
        var font = UIManager.getFont("Label.font");
        return font == null ? new Font(Font.DIALOG, Font.PLAIN, 12) : font;
    }

    public String getFontFace() { return Objects.requireNonNullElse(fontFace, defaultFont().getFamily()); }
    public void setFontFace(String value) { fontFace = value; }
    public int getFontSize() { return Math.round(getFontSize2D()); }
    public void setFontSize(int value) { setFontSize2D(value); }
    public float getFontSize2D() { return fontSize == 0f ? getDefFontSize() : fontSize; }
    public void setFontSize2D(float value) { fontSize = positive(value); }
    public float getFontScale() { return fontScale; }
    public void setFontScale(float value) { fontScale = positive(value); }
    public float getIdeScale() { return ideScale; }
    public void setIdeScale(float value) { ideScale = positive(value); }
    public float getPresentationModeIdeScale() { return presentationModeIdeScale; }
    public void setPresentationModeIdeScale(float value) { presentationModeIdeScale = positive(value); }
    public int getPresentationModeFontSize() { return Math.round(UISettingsUtils.with(this).getPresentationModeFontSize()); }
    public void setPresentationModeFontSize(int value) { UISettingsUtils.with(this).setPresentationModeFontSize(value); }
    public float getCurrentIdeScale() { return getPresentationMode() ? presentationModeIdeScale : ideScale; }
    public void setCurrentIdeScale(float value) {
        positive(value);
        if (UISettingsUtils.percentValue(value) == UISettingsUtils.percentValue(getCurrentIdeScale())) return;
        if (getPresentationMode()) setPresentationModeIdeScale(value);
        else setIdeScale(value);
    }

    static float positive(float value) {
        if (!Float.isFinite(value) || value <= 0) throw new IllegalArgumentException("Expected a positive and finite UI scale");
        return value;
    }

    public AntialiasingType getIdeAAType() { return ideAAType; }
    public void setIdeAAType(AntialiasingType value) { ideAAType = Objects.requireNonNull(value); }
    public AntialiasingType getEditorAAType() { return editorAAType; }
    public void setEditorAAType(AntialiasingType value) { editorAAType = Objects.requireNonNull(value); }

    public static boolean isIdeHelpTooltipEnabled() { return Companion.isIdeHelpTooltipEnabled(); }
    public static Object getEditorFractionalMetricsHint() { return Companion.getEditorFractionalMetricsHint(); }
    public static void setupFractionalMetrics(Graphics2D graphics) { Companion.setupFractionalMetrics(graphics); }
    public static void setupFractionalMetrics(JComponent component) { Companion.setupFractionalMetrics(component); }
    public static void setupAntialiasing(Graphics graphics) { Companion.setupAntialiasing(graphics); }
    public static void setupComponentAntialiasing(JComponent component) { Companion.setupComponentAntialiasing(component); }
    public static void setupEditorAntialiasing(JComponent component) { Companion.setupEditorAntialiasing(component); }
    public static float getDefFontScale() { return Companion.getDefFontScale(); }
    public static float getDefFontSize() { return Companion.getDefFontSize(); }
    public static float restoreFontSize(float size, Float scale) { return Companion.restoreFontSize(size, scale); }

    public static final class Companion {
        public Companion(DefaultConstructorMarker marker) {}
        public UISettings getInstance() { return ApplicationManager.getApplication().getService(UISettings.class); }
        public UISettings getInstanceOrNull() { return ApplicationManager.getApplication().getServiceIfCreated(UISettings.class); }
        public UISettings getShadowInstance() {
            var live = getInstanceOrNull();
            return live == null ? ApplicationManager.getApplication().getService(Shadow.class).settings : live;
        }
        public boolean isIdeHelpTooltipEnabled() { return javax.swing.ToolTipManager.sharedInstance().isEnabled(); }
        public Object getPreferredFractionalMetricsValue() { return RenderingHints.VALUE_FRACTIONALMETRICS_ON; }
        public Object getEditorFractionalMetricsHint() { return getPreferredFractionalMetricsValue(); }
        public void setupFractionalMetrics(Graphics2D graphics) {
            graphics.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, getPreferredFractionalMetricsValue());
        }
        public void setupFractionalMetrics(JComponent component) {
            component.putClientProperty(RenderingHints.KEY_FRACTIONALMETRICS, getPreferredFractionalMetricsValue());
        }
        public void setupAntialiasing(Graphics graphics) {
            if (graphics instanceof Graphics2D scaled) {
                scaled.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, AntialiasingType.getKeyForCurrentScope(false));
                setupFractionalMetrics(scaled);
            }
        }
        public void setupComponentAntialiasing(JComponent component) {
            component.putClientProperty(RenderingHints.KEY_TEXT_ANTIALIASING, AntialiasingType.getKeyForCurrentScope(false));
        }
        public void setupEditorAntialiasing(JComponent component) {
            component.putClientProperty(RenderingHints.KEY_TEXT_ANTIALIASING, AntialiasingType.getKeyForCurrentScope(true));
            setupFractionalMetrics(component);
        }
        public float getDefFontScale() { return 1f; }
        public float getDefFontSize() { return defaultFont().getSize2D(); }
        public float restoreFontSize(float size, Float scale) {
            if (!Float.isFinite(size) || size <= 0) return getDefFontSize();
            return scale == null || !Float.isFinite(scale) || scale <= 0 ? size : size / scale * getDefFontScale();
        }
    }

    public boolean getHideToolStripes() { return state.getHideToolStripes(); }
    public void setHideToolStripes(boolean value) { state.setHideToolStripes(value); }
    public boolean getReuseNotModifiedTabs() { return state.getReuseNotModifiedTabs(); }
    public void setReuseNotModifiedTabs(boolean value) { state.setReuseNotModifiedTabs(value); }
    public boolean getOpenTabsInMainWindow() { return state.getOpenTabsInMainWindow(); }
    public void setOpenTabsInMainWindow(boolean value) { state.setOpenTabsInMainWindow(value); }
    public boolean getOpenInPreviewTabIfPossible() { return state.getOpenInPreviewTabIfPossible(); }
    public void setOpenInPreviewTabIfPossible(boolean value) { state.setOpenInPreviewTabIfPossible(value); }
    public boolean getWideScreenSupport() { return state.getWideScreenSupport(); }
    public void setWideScreenSupport(boolean value) { state.setWideScreenSupport(value); }
    public boolean getShowMainToolbar() { return state.getShowMainToolbar(); }
    public void setShowMainToolbar(boolean value) { state.setShowMainToolbar(value); }
    public boolean getShowNewMainToolbar() { return state.getShowNewMainToolbar(); }
    public void setShowNewMainToolbar(boolean value) { state.setShowNewMainToolbar(value); }
    public boolean getShowStatusBar() { return state.getShowStatusBar(); }
    public void setShowStatusBar(boolean value) { state.setShowStatusBar(value); }
    public boolean getShowMainMenu() { return state.getShowMainMenu(); }
    public void setShowMainMenu(boolean value) { state.setShowMainMenu(value); }
    public boolean getShowNavigationBar() { return state.getShowNavigationBar(); }
    public void setShowNavigationBar(boolean value) { state.setShowNavigationBar(value); }
    public boolean getShowMembersInNavigationBar() { return state.getShowMembersInNavigationBar(); }
    public void setShowMembersInNavigationBar(boolean value) { state.setShowMembersInNavigationBar(value); }
    public boolean getShowFileIconInTabs() { return state.getShowFileIconInTabs(); }
    public boolean getHideKnownExtensionInTabs() { return state.getHideKnownExtensionInTabs(); }
    public boolean getShowTreeIndentGuides() { return state.getShowTreeIndentGuides(); }
    public void setShowTreeIndentGuides(boolean value) { state.setShowTreeIndentGuides(value); }
    public boolean getCompactTreeIndents() { return state.getCompactTreeIndents(); }
    public void setCompactTreeIndents(boolean value) { state.setCompactTreeIndents(value); }
    public boolean getShowTabsTooltips() { return state.getShowTabsTooltips(); }
    public void setShowTabsTooltips(boolean value) { state.setShowTabsTooltips(value); }
    public boolean getShowDirectoryForNonUniqueFilenames() { return state.getShowDirectoryForNonUniqueFilenames(); }
    public void setShowDirectoryForNonUniqueFilenames(boolean value) { state.setShowDirectoryForNonUniqueFilenames(value); }
    public boolean getSmoothScrolling() { return state.getSmoothScrolling(); }
    public void setSmoothScrolling(boolean value) { state.setSmoothScrolling(value); }
    public boolean getPresentationMode() { return state.getPresentationMode(); }
    public void setPresentationMode(boolean value) { state.setPresentationMode(value); }
    public boolean getOverrideLafFonts() { return state.getOverrideLafFonts(); }
    public void setOverrideLafFonts(boolean value) { state.setOverrideLafFonts(value); }
    public boolean getDisableMnemonics() { return state.getDisableMnemonics(); }
    public void setDisableMnemonics(boolean value) { state.setDisableMnemonics(value); }
    public boolean getDisableMnemonicsInControls() { return state.getDisableMnemonicsInControls(); }
    public void setDisableMnemonicsInControls(boolean value) { state.setDisableMnemonicsInControls(value); }
    public int getRecentFilesLimit() { return state.getRecentFilesLimit(); }
    public void setRecentFilesLimit(int value) { state.setRecentFilesLimit(value); }
    public int getEditorTabPlacement() { return state.getEditorTabPlacement(); }
    public void setEditorTabPlacement(int value) { state.setEditorTabPlacement(value); }
    public int getMaxLookupWidth() { return state.getMaxLookupWidth(); }
    public void setMaxLookupWidth(int value) { state.setMaxLookupWidth(value); }
    public UIDensity getUiDensity() { return state.getUiDensity(); }
    public void setUiDensity(UIDensity value) { state.setUiDensity(value); }
    public ColorBlindness getColorBlindness() { return state.getColorBlindness(); }
    public void setColorBlindness(ColorBlindness value) { state.setColorBlindness(value); }
}
