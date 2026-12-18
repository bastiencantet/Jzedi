package com.intellij.codeInspection;

import com.intellij.codeHighlighting.HighlightDisplayLevel;
import com.intellij.lang.LanguageExtension;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.text.HtmlChunk;
import com.intellij.psi.PsiElement;
import com.intellij.util.xmlb.XmlSerializer;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import org.jdom.Element;

public abstract class InspectionProfileEntry implements BatchSuppressableTool {
    private static final LanguageExtension<InspectionSuppressor> SUPPRESSORS = new LanguageExtension<>("lang.inspectionSuppressor");
    private DefaultNameProvider nameProvider;

    public interface DefaultNameProvider {
        String getDefaultShortName();
        String getGroupKey();
        String getDefaultDisplayName();
        String getDefaultGroupDisplayName();
    }

    @java.beans.Transient
    public DefaultNameProvider getNameProvider() { return nameProvider; }
    public void setNameProvider(DefaultNameProvider value) { nameProvider = value; }
    public String getAlternativeID() { return null; }
    public String getSuppressId() { return getShortName(); }
    public String getMainToolId() { return getShortName(); }
    public String getShortName() {
        String configured = nameProvider == null ? null : nameProvider.getDefaultShortName();
        return configured != null ? configured : getShortName(getClass().getSimpleName());
    }

    public static String getShortName(String name) {
        if (name.endsWith("Inspection")) name = name.substring(0, name.length() - "Inspection".length());
        if (name.endsWith("InspectionBase")) name = name.substring(0, name.length() - "InspectionBase".length());
        return name;
    }

    public String getDisplayName() {
        String configured = nameProvider == null ? null : nameProvider.getDefaultDisplayName();
        return configured == null ? getShortName() : configured;
    }
    public String getGroupDisplayName() {
        String configured = nameProvider == null ? null : nameProvider.getDefaultGroupDisplayName();
        return configured == null ? getGeneralGroupName() : configured;
    }
    public String getGroupKey() { return nameProvider == null ? null : nameProvider.getGroupKey(); }
    public String[] getGroupPath() { return new String[] {getGroupDisplayName()}; }
    public static String getGeneralGroupName() { return "General"; }
    public String getLanguage() { return null; }
    public boolean isEnabledByDefault() { return false; }
    public HighlightDisplayLevel getDefaultLevel() { return HighlightDisplayLevel.WARNING; }
    public HtmlChunk getDescriptionAddendum() { return null; }
    public String getStaticDescription() { return null; }
    public String getEditorAttributesKey() { return null; }
    public String getDescriptionFileName() { return getShortName() + ".html"; }
    public void cleanup(Project project) {}

    public String loadDescription() {
        String description = getStaticDescription();
        if (description != null) return description;
        try (var stream = getClass().getResourceAsStream("/inspectionDescriptions/" + getDescriptionFileName())) {
            return stream == null ? null : new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException failure) { throw new UncheckedIOException("Cannot read inspection description", failure); }
    }

    public void readSettings(Element element) { XmlSerializer.deserializeInto(this, element); }
    public void writeSettings(Element element) {
        for (var option : XmlSerializer.serialize(this).getChildren()) element.addContent(option.clone());
    }

    public static Collection<InspectionSuppressor> getSuppressors(PsiElement element) {
        return element == null ? List.of() : SUPPRESSORS.allForLanguage(element.getLanguage());
    }

    @Override public boolean isSuppressedFor(PsiElement element) {
        var alternative = getAlternativeID();
        for (var suppressor : getSuppressors(element)) {
            if (suppressor.isSuppressedFor(element, getSuppressId())
                    || alternative != null && suppressor.isSuppressedFor(element, alternative)) return true;
        }
        return false;
    }

    @Override public SuppressQuickFix[] getBatchSuppressActions(PsiElement element) {
        var fixes = new ArrayList<SuppressQuickFix>();
        for (var suppressor : getSuppressors(element)) {
            for (var fix : suppressor.getSuppressActions(element, getSuppressId())) {
                if (fix != null && fix.isAvailable(element.getProject(), element)) fixes.add(fix);
            }
        }
        return fixes.toArray(SuppressQuickFix.EMPTY_ARRAY);
    }
}
