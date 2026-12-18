package com.intellij.util.graph;

import java.util.Collection;
import java.util.Iterator;

public interface OutboundSemiGraph<Node> {
    Collection<Node> getNodes();
    Iterator<Node> getOut(Node node);
}
