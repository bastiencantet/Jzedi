package com.intellij.util.graph;

import java.util.Collection;
import java.util.Iterator;

public interface InboundSemiGraph<Node> {
    Collection<Node> getNodes();
    Iterator<Node> getIn(Node node);
}
