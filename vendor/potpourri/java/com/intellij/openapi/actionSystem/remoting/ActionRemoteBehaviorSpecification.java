package com.intellij.openapi.actionSystem.remoting;

/** Declares remote action behavior as metadata for the action system. */
public interface ActionRemoteBehaviorSpecification {
    /** Returns the declared behavior, or null to use the default. */
    ActionRemoteBehavior getBehavior();

    interface Frontend extends ActionRemoteBehaviorSpecification {
        @Override default ActionRemoteBehavior getBehavior() {
            return ActionRemoteBehavior.FrontendOnly;
        }
    }

    interface FrontendThenBackend extends ActionRemoteBehaviorSpecification {
        @Override default ActionRemoteBehavior getBehavior() {
            return ActionRemoteBehavior.FrontendThenBackend;
        }
    }

    interface FrontendOtherwiseBackend extends ActionRemoteBehaviorSpecification {
        @Override default ActionRemoteBehavior getBehavior() {
            return ActionRemoteBehavior.FrontendOtherwiseBackend;
        }
    }

    interface BackendOnly extends ActionRemoteBehaviorSpecification {
        @Override default ActionRemoteBehavior getBehavior() {
            return ActionRemoteBehavior.BackendOnly;
        }
    }

    interface Duplicated extends ActionRemoteBehaviorSpecification {
        @Override default ActionRemoteBehavior getBehavior() {
            return ActionRemoteBehavior.Duplicated;
        }
    }

    interface Disabled extends ActionRemoteBehaviorSpecification {
        @Override default ActionRemoteBehavior getBehavior() {
            return ActionRemoteBehavior.Disabled;
        }
    }
}
