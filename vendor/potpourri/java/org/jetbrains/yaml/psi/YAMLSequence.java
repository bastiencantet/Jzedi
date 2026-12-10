package org.jetbrains.yaml.psi;

import java.util.List;

public interface YAMLSequence extends YAMLCompoundValue {
    List<YAMLSequenceItem> getItems();
}
