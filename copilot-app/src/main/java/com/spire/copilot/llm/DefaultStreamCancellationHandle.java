package com.spire.copilot.llm;

import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Thread-safe cancellation flag. The registered cancel action runs at most
 * once; actions must be idempotent because a late registration on an already
 * cancelled handle runs immediately.
 */
public final class DefaultStreamCancellationHandle implements StreamCancellationHandle {

    private final AtomicBoolean cancelled = new AtomicBoolean(false);
    private volatile Runnable cancelAction;

    @Override
    public void cancel() {
        if (cancelled.compareAndSet(false, true)) {
            Runnable action = cancelAction;
            if (action != null) {
                action.run();
            }
        }
    }

    @Override
    public boolean isCancelled() {
        return cancelled.get();
    }

    public void onCancel(Runnable action) {
        if (cancelled.get()) {
            action.run();
            return;
        }
        this.cancelAction = action;
        if (cancelled.get()) {
            action.run();
        }
    }
}
