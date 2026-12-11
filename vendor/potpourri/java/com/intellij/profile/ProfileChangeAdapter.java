package com.intellij.profile;

import com.intellij.codeInspection.InspectionProfile;
import com.intellij.util.messages.Topic;

public interface ProfileChangeAdapter {
    Topic<ProfileChangeAdapter> TOPIC = new Topic<>(ProfileChangeAdapter.class, Topic.BroadcastDirection.TO_CHILDREN);

    default void profileChanged(InspectionProfile profile) {}
    default void profileActivated(InspectionProfile oldProfile, InspectionProfile newProfile) {}
}
