package org.jetbrains.yaml.psi;

import java.util.Collection;

public interface YAMLMapping extends YAMLCompoundValue {
    Collection<YAMLKeyValue> getKeyValues();
    YAMLKeyValue getKeyValueByKey(String key);
    void putKeyValue(YAMLKeyValue keyValue);
    void deleteKeyValue(YAMLKeyValue keyValue);
}
