package com.spire.copilot.llm;

/**
 * Handle to a running streaming call. cancel() is idempotent and must stop
 * the model stream so no further callback events are produced.
 */
public interface StreamCancellationHandle {

    void cancel();

    boolean isCancelled();
}
