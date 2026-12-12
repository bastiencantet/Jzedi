package com.intellij.openapi.actionSystem;

public final class ActionPlaces {
    public static final String NOTIFICATION = "Notification";
    public static final String SERVICES_POPUP = "ServicesPopup";
    public static final String SERVICES_TOOLBAR = "ServicesToolbar";
    public static final String SERVICES_TREE_TOOLBAR = SERVICES_TOOLBAR;

    private ActionPlaces() {}

    public static String getPopupPlace(String place) { return getActionGroupPopupPlace(place); }

    public static String getActionGroupPopupPlace(String place) {
        return place == null || place.isBlank() ? "ActionGroupPopup" : place + ".ActionGroupPopup";
    }
}
