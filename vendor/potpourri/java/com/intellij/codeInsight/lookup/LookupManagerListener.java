package com.intellij.codeInsight.lookup;

import com.intellij.util.messages.Topic;

public interface LookupManagerListener {
    Topic<LookupManagerListener> TOPIC = Topic.create("lookup manager listener", LookupManagerListener.class);

    void activeLookupChanged(Lookup oldLookup, Lookup newLookup);
}
