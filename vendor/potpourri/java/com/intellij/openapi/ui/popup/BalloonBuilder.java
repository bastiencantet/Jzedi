package com.intellij.openapi.ui.popup;

import com.intellij.openapi.Disposable;
import java.awt.Color;
import java.awt.Insets;
import java.awt.event.ActionListener;

public interface BalloonBuilder {
    BalloonBuilder setBorderColor(Color color);
    BalloonBuilder setBorderInsets(Insets insets);
    BalloonBuilder setFillColor(Color color);
    BalloonBuilder setHideOnClickOutside(boolean hide);
    BalloonBuilder setCloseButtonEnabled(boolean enabled);
    BalloonBuilder setFadeoutTime(long milliseconds);
    BalloonBuilder setHideOnLinkClick(boolean hide);
    BalloonBuilder setClickHandler(ActionListener handler, boolean closeOnClick);
    BalloonBuilder setDialogMode(boolean dialogMode);
    BalloonBuilder setTitle(String title);
    BalloonBuilder setContentInsets(Insets insets);
    BalloonBuilder setShadow(boolean shadow);
    BalloonBuilder setRequestFocus(boolean requestFocus);
    BalloonBuilder setHideOnCloseClick(boolean hide);
    BalloonBuilder setDisposable(Disposable parent);
    Balloon createBalloon();
}
