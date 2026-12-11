package com.github.weisj.jsvg;

import com.github.weisj.jsvg.view.FloatSize;
import java.awt.Graphics2D;
import javax.swing.JComponent;

/** Compile-only signature for the verified desktop runtime. */
public final class SVGDocument {
    public native FloatSize size();
    public native void render(JComponent component, Graphics2D graphics);
}
