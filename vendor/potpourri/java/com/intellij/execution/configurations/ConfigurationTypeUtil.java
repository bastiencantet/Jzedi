package com.intellij.execution.configurations;

import java.util.Objects;

public final class ConfigurationTypeUtil {
    public static final ConfigurationTypeUtil INSTANCE = new ConfigurationTypeUtil();

    private ConfigurationTypeUtil() {}

    public static <T extends ConfigurationType> T findConfigurationType(Class<T> type) {
        var registered = ConfigurationType.CONFIGURATION_TYPE_EP.findExtension(Objects.requireNonNull(type));
        if (registered == null) throw new AssertionError("Unknown configuration type " + type.getName());
        return registered;
    }

    public static ConfigurationType findConfigurationType(String id) {
        Objects.requireNonNull(id);
        for (var type : ConfigurationType.CONFIGURATION_TYPE_EP.getExtensionList()) {
            if (id.equals(type.getId())) return type;
        }
        return null;
    }
}
