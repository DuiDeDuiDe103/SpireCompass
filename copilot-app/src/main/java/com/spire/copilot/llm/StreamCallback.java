package com.spire.copilot.llm;

/**
 * Callback driving SSE emission while a model streams. Implementations must be
 * safe to invoke from the client's worker thread; cancelled tasks stop
 * receiving events before onContent is called (client contract).
 */
public interface StreamCallback {

    void onContent(String delta);

    void onComplete();

    void onError(Throwable error);
}
