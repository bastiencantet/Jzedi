package com.intellij.openapi.util.registry;

public final class Registry {
    public static final Companion Companion = new Companion();

    public static boolean is(String key) { return RegistryManager.getInstance().is(key); }
    public static boolean is(String key, boolean fallback) { return RegistryManager.getInstance().is(key, fallback); }
    public static RegistryValue get(String key) { return RegistryManager.getInstance().get(key); }
    public static String stringValue(String key) { return RegistryManager.getInstance().stringValue(key); }
    public static int intValue(String key) { return RegistryManager.getInstance().intValue(key); }
    public static int intValue(String key, int fallback) { return RegistryManager.getInstance().intValue(key, fallback); }

    /** The fallback also replaces a value outside the accepted range. */
    public static int intValue(String key, int fallback, int minimum, int maximum) {
        if (fallback < minimum || fallback > maximum) throw new IllegalArgumentException("Default is outside the range of " + key);
        int value = intValue(key, fallback);
        return value < minimum || value > maximum ? fallback : value;
    }

    public static double doubleValue(String key) { return Double.parseDouble(stringValue(key)); }
    public static double doubleValue(String key, double fallback) {
        String value = RegistryManager.getInstance().stringValue(key, null);
        try { return value == null ? fallback : Double.parseDouble(value); }
        catch (NumberFormatException invalid) { return fallback; }
    }

    public static final class Companion {
        public boolean is(String key) { return Registry.is(key); }
        public boolean is(String key, boolean fallback) { return Registry.is(key, fallback); }
        public RegistryValue get(String key) { return Registry.get(key); }
        public String stringValue(String key) { return Registry.stringValue(key); }
        public String stringValue(String key, String fallback) { return RegistryManager.getInstance().stringValue(key, fallback); }
        public int intValue(String key) { return Registry.intValue(key); }
        public int intValue(String key, int fallback) { return Registry.intValue(key, fallback); }
        public int intValue(String key, int fallback, int minimum, int maximum) {
            return Registry.intValue(key, fallback, minimum, maximum);
        }
        public double doubleValue(String key) { return Registry.doubleValue(key); }
        public double doubleValue(String key, double fallback) { return Registry.doubleValue(key, fallback); }
    }
}
