package com.intellij.openapi.actionSystem;

public final class ActionPlaces {
    private ActionPlaces() {}

    public static String getPopupPlace(String place) { return getActionGroupPopupPlace(place); }

    public static String getActionGroupPopupPlace(String place) {
        return place == null || place.isBlank() ? "ActionGroupPopup" : place + ".ActionGroupPopup";
    }
}
