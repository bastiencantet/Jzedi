package potpourri;

import com.intellij.openapi.actionSystem.DataContext;
import com.intellij.openapi.actionSystem.PlatformCoreDataKeys;
import com.intellij.openapi.application.Application;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.application.ModalityState;
import com.intellij.openapi.util.ActionCallback;
import com.intellij.openapi.util.ExpirableRunnable;
import com.intellij.openapi.wm.IdeFocusManager;
import com.intellij.openapi.wm.IdeFrame;
import java.awt.Component;
import java.awt.GraphicsEnvironment;
import java.awt.Window;
import java.lang.ref.WeakReference;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import javax.swing.JComponent;
import javax.swing.SwingUtilities;

/** Worker-local focus and action data. Never consult another window's global Swing focus owner. */
public final class WorkerFocus extends IdeFocusManager {
    private final Application owner = ApplicationManager.getApplication();
    private final ThreadLocal<DataContext> overrides = new ThreadLocal<>();
    private final Set<ActionCallback> requests = new HashSet<>();
    private volatile WeakReference<Window> last = new WeakReference<>(null);
    private volatile boolean disposed;

    public DataContext currentContext() { return disposed ? null : overrides.get(); }

    @Override public void runOnOwnContext(DataContext context, Runnable action) {
        if (disposed || owner != ApplicationManager.getApplication()) return;
        var previous = overrides.get();
        overrides.set(Objects.requireNonNull(context));
        try { action.run(); }
        finally {
            if (previous == null) overrides.remove();
            else overrides.set(previous);
        }
    }

    @Override public ActionCallback requestFocus(Component component, boolean forced) {
        Objects.requireNonNull(component);
        if (!isFocusTransferEnabled()) return ActionCallback.REJECTED;
        // The SDK headless focus manager acknowledges the request without creating an AWT peer.
        if (GraphicsEnvironment.isHeadless()) return ActionCallback.DONE;
        var result = new ActionCallback();
        synchronized (requests) {
            if (disposed) return ActionCallback.REJECTED;
            requests.add(result);
        }
        result.doWhenProcessed(() -> { synchronized (requests) { requests.remove(result); } });
        Runnable request = () -> {
            try {
                var window = SwingUtilities.getWindowAncestor(component);
                if (disposed || window == null || !component.isShowing() || !component.isEnabled()) {
                    result.setRejected();
                    return;
                }
                if (component.isFocusOwner() || component.requestFocusInWindow()) {
                    last = new WeakReference<>(window);
                    result.setDone();
                } else if (forced && window.isActive() && component.isFocusable()) {
                    component.requestFocus();
                    last = new WeakReference<>(window);
                    result.setDone();
                } else result.setRejected();
            } catch (RuntimeException | Error failure) {
                result.reject(failure.getMessage());
                throw failure;
            }
        };
        if (SwingUtilities.isEventDispatchThread()) request.run();
        else owner.invokeLater(request);
        return result;
    }

    @Override public boolean isFocusTransferEnabled() {
        return !disposed && !owner.isDisposed() && owner == ApplicationManager.getApplication();
    }

    @Override public JComponent getFocusTargetFor(JComponent component) {
        if (GraphicsEnvironment.isHeadless() || !isFocusTransferEnabled() || !component.isEnabled()) return null;
        if (component.isFocusCycleRoot() || component.isFocusTraversalPolicyProvider()) {
            var policy = component.getFocusTraversalPolicy();
            if (policy != null && policy.getDefaultComponent(component) instanceof JComponent target) return target;
        }
        return component.isFocusable() ? component : null;
    }

    @Override public void doWhenFocusSettlesDown(Runnable action) {
        doWhenFocusSettlesDown(action, ModalityState.defaultModalityState());
    }

    @Override public void doWhenFocusSettlesDown(ExpirableRunnable action) {
        doWhenFocusSettlesDown((Runnable) action);
    }

    @Override public void doWhenFocusSettlesDown(Runnable action, ModalityState modality) {
        Objects.requireNonNull(action);
        Objects.requireNonNull(modality);
        if (!isFocusTransferEnabled()) return;
        Runnable deliver = () -> {
            if (!disposed && (!(action instanceof ExpirableRunnable expiring) || !expiring.isExpired())) action.run();
        };
        if (GraphicsEnvironment.isHeadless()) deliver.run();
        else owner.invokeLater(deliver, modality);
    }

    @Override public Window getLastFocusedIdeWindow() {
        Window window = last.get();
        return !isFocusTransferEnabled() || window == null || !window.isDisplayable() ? null : window;
    }

    @Override public Component getFocusOwner() {
        DataContext current = currentContext();
        if (current != null) {
            Component component = PlatformCoreDataKeys.CONTEXT_COMPONENT.getData(current);
            if (component != null) return component;
        }
        var window = getLastFocusedIdeWindow();
        return window == null ? null : window.getFocusOwner();
    }

    @Override public Component getFocusedDescendantFor(Component component) {
        var focused = getFocusOwner();
        return focused != null && SwingUtilities.isDescendingFrom(focused, component) ? focused : null;
    }

    @Override public Component getLastFocusedFor(Window window) {
        return window != null && getLastFocusedIdeWindow() == window ? window.getMostRecentFocusOwner() : null;
    }

    @Override public IdeFrame getLastFocusedFrame() {
        var context = currentContext();
        if (context != null) {
            var frame = IdeFrame.KEY.getData(context);
            if (frame != null) return frame;
        }
        return getLastFocusedIdeWindow() instanceof IdeFrame frame ? frame : null;
    }

    @Override public void toFront(JComponent component) {
        var window = SwingUtilities.getWindowAncestor(component);
        if (window != null && getLastFocusedIdeWindow() == window) window.toFront();
    }

    @Override public void dispose() {
        List<ActionCallback> pending;
        synchronized (requests) {
            disposed = true;
            pending = List.copyOf(requests);
            requests.clear();
        }
        last.clear();
        overrides.remove();
        pending.forEach(ActionCallback::setRejected);
    }
}
