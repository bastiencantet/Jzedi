package kotlinx.coroutines;

import kotlin.coroutines.CoroutineContext;

/** Compile-only Kotlin ABI. The worker uses the pinned coroutine runtime. */
public interface CopyableThreadContextElement<S> extends ThreadContextElement<S> {
    CopyableThreadContextElement<S> copyForChild();
    CoroutineContext mergeForChild(CoroutineContext.Element overwritingElement);
}
