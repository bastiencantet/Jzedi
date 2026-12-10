package com.intellij.ui.dsl.builder;

public interface AlignX extends Align {
    final class FILL implements AlignX {
        public static final FILL INSTANCE = new FILL();
        private FILL() {}
    }
}
