package com.intellij.internal.statistic.eventLog.events;

import com.intellij.internal.statistic.eventLog.FeatureUsageData;
import kotlin.jvm.functions.Function1;
import java.util.List;

public final class EventFields {
    public static final EventFields INSTANCE = new EventFields();
    public static final IntEventField Count = Int("count");
    public static final BooleanEventField Enabled = Boolean("enabled");
    public static final LongEventField DurationMs = Long("duration_ms");
    public static final PrimitiveEventField<String> Version = text("version", null, Object::toString);
    public static final PrimitiveEventField<String> LanguageById = text("language", null, Object::toString);
    public static final PrimitiveEventField<String> ActionPlace = text("place", null, Object::toString);
    public static final PrimitiveEventField<com.intellij.lang.Language> Language = Language("language", null);
    public static final PrimitiveEventField<com.intellij.openapi.fileTypes.FileType> FileType =
            text("file_type", null, com.intellij.openapi.fileTypes.FileType::getName);
    private EventFields() {}
    private static <T> PrimitiveEventField<T> text(String name, String description, java.util.function.Function<T,String> transform) {
        return new PrimitiveEventField<T>(description) {
            @Override public String getName() { return name; }
            @Override public List<String> getValidationRule() { return List.of("{util#" + name + "}"); }
            @Override public void addData(FeatureUsageData data, T value) {
                if (value != null) data.addData(name, transform.apply(value));
            }
        };
    }
    public static PrimitiveEventField<com.intellij.lang.Language> Language(String name, String description) {
        return text(name, description, com.intellij.lang.Language::getID);
    }
    public static BooleanEventField Boolean(String name) { return new BooleanEventField(name); }
    public static BooleanEventField Boolean(String name, String description) { return new BooleanEventField(name, description); }
    public static BooleanEventField Boolean$default(String name, String description, int mask, Object unused) {
        return Boolean(name, (mask & 2) != 0 ? null : description);
    }
    public static IntEventField Int(String name) { return new IntEventField(name); }
    public static IntEventField Int(String name, String description) { return new IntEventField(name, description); }
    public static IntEventField Int$default(String name, String description, int mask, Object unused) {
        return Int(name, (mask & 2) != 0 ? null : description);
    }
    public static LongEventField Long(String name) { return new LongEventField(name); }
    public static LongEventField Long(String name, String description) { return new LongEventField(name, description); }
    public static LongEventField Long$default(String name, String description, int mask, Object unused) {
        return Long(name, (mask & 2) != 0 ? null : description);
    }
    public static FloatEventField Float(String name) { return new FloatEventField(name); }
    public static FloatEventField Float(String name, String description) { return new FloatEventField(name, description); }
    public static FloatEventField Float$default(String name, String description, int mask, Object unused) {
        return Float(name, (mask & 2) != 0 ? null : description);
    }
    public static DoubleEventField Double(String name) { return new DoubleEventField(name); }
    public static DoubleEventField Double(String name, String description) { return new DoubleEventField(name, description); }
    public static DoubleEventField Double$default(String name, String description, int mask, Object unused) {
        return Double(name, (mask & 2) != 0 ? null : description);
    }
    public static ClassEventField Class(String name) { return new ClassEventField(name); }
    public static ClassEventField Class(String name, String description) { return new ClassEventField(name, description); }
    public static ClassEventField Class$default(String name, String description, int mask, Object unused) {
        return Class(name, (mask & 2) != 0 ? null : description);
    }
    public static RoundedIntEventField RoundedInt(String name) { return new RoundedIntEventField(name); }
    public static RoundedIntEventField RoundedInt(String name, String description) { return new RoundedIntEventField(name, description); }
    public static RoundedIntEventField RoundedInt$default(String name, String description, int mask, Object unused) {
        return RoundedInt(name, (mask & 2) != 0 ? null : description);
    }
    public static RoundedLongEventField RoundedLong(String name) { return new RoundedLongEventField(name); }
    public static RoundedLongEventField RoundedLong(String name, String description) { return new RoundedLongEventField(name, description); }
    public static RoundedLongEventField RoundedLong$default(String name, String description, int mask, Object unused) {
        return RoundedLong(name, (mask & 2) != 0 ? null : description);
    }
    public static StringEventField String(String name, List<String> values) { return String(name, values, null); }
    public static StringEventField String(String name, List<String> values, String description) {
        return new StringEventField.ValidatedByAllowedValues(name, values, description);
    }
    public static StringListEventField StringList(String name, List<String> values) { return StringList(name, values, null); }
    public static StringListEventField StringList(String name, List<String> values, String description) {
        return new StringListEventField.ValidatedByAllowedValues(name, values, description);
    }
    public Function1<Object,String> getDefaultEnumTransform() { return value -> ((Enum<?>) value).name(); }
    public static <T extends Enum<?>> EnumEventField<T> Enum(String name, Class<T> type, Function1<? super T,String> transform) {
        return Enum(name, type, null, transform);
    }
    public static <T extends Enum<?>> EnumEventField<T> Enum(String name, Class<T> type, String description, Function1<? super T,String> transform) {
        return new EnumEventField<>(name, type, description, transform);
    }
    public static <T extends Enum<?>> EnumEventField<T> Enum$default(String name, Class<T> type, Function1<? super T,String> transform, int mask, Object marker) {
        return Enum(name, type, (mask & 4) == 0 ? transform : null);
    }
    public static <T extends Enum<?>> EnumEventField<T> Enum$default(String name, Class<T> type, String description, Function1<? super T,String> transform, int mask, Object marker) {
        return Enum(name, type, (mask & 4) == 0 ? description : null, (mask & 8) == 0 ? transform : null);
    }
    public static StringEventField StringValidatedByCustomRule(String name, Class<?> rule) {
        return StringValidatedByCustomRule(name, rule, null);
    }
    public static StringEventField StringValidatedByCustomRule(String name, Class<?> rule, String description) {
        return String(name, List.of("{util#" + rule.getName() + "}"), description);
    }
    public static StringEventField StringValidatedByRegexpReference(String name, String rule) {
        return StringValidatedByRegexpReference(name, rule, null);
    }
    public static StringEventField StringValidatedByRegexpReference(String name, String rule, String description) {
        return String(name, List.of("{regexp#" + rule + "}"), description);
    }
    public static StringEventField StringValidatedByRegexpReference$default(String name, String rule, String description, int mask, Object marker) {
        return StringValidatedByRegexpReference(name, rule, (mask & 4) == 0 ? description : null);
    }
    public static StringEventField StringValidatedByInlineRegexp(String name, String rule) {
        return StringValidatedByInlineRegexp(name, rule, null);
    }
    public static StringEventField StringValidatedByInlineRegexp(String name, String rule, String description) {
        return String(name, List.of("{regexp#" + rule + "}"), description);
    }
    public static StringEventField StringValidatedByInlineRegexp$default(String name, String rule, String description, int mask, Object marker) {
        return StringValidatedByInlineRegexp(name, rule, (mask & 4) == 0 ? description : null);
    }
    public static StringEventField StringValidatedByEnum(String name, String rule) {
        return StringValidatedByEnum(name, rule, null);
    }
    public static StringEventField StringValidatedByEnum(String name, String rule, String description) {
        return String(name, List.of("{enum#" + rule + "}"), description);
    }
    public static StringEventField StringValidatedByEnum$default(String name, String rule, String description, int mask, Object marker) {
        return StringValidatedByEnum(name, rule, (mask & 4) == 0 ? description : null);
    }
    public static StringEventField StringValidatedByDictionary(String name, String rule) {
        return StringValidatedByDictionary(name, rule, null);
    }
    public static StringEventField StringValidatedByDictionary(String name, String rule, String description) {
        return String(name, List.of("{dictionary#" + rule + "}"), description);
    }
    public static StringEventField StringValidatedByDictionary$default(String name, String rule, String description, int mask, Object marker) {
        return StringValidatedByDictionary(name, rule, (mask & 4) == 0 ? description : null);
    }
}
