package com.spire.copilot.llm;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;

/**
 * Deterministic LLM stand-in for tests and offline runs. Emits a scripted
 * text chunk by chunk, optionally with delay (for cancellation tests) or a
 * failure (for error-path tests).
 */
public class MockLlmClient implements LlmClient {

    private static final Executor DEFAULT_EXECUTOR = Executors.newCachedThreadPool(r -> {
        Thread t = new Thread(r, "mock-llm-stream");
        t.setDaemon(true);
        return t;
    });

    private final List<String> chunks;
    private final long chunkDelayMs;
    private final Throwable failure;
    private final Executor executor;

    private MockLlmClient(List<String> chunks, long chunkDelayMs, Throwable failure, Executor executor) {
        this.chunks = chunks;
        this.chunkDelayMs = chunkDelayMs;
        this.failure = failure;
        this.executor = executor;
    }

    public static MockLlmClient of(String text, int chunkSize) {
        return new MockLlmClient(split(text, chunkSize), 0, null, DEFAULT_EXECUTOR);
    }

    public static MockLlmClient withDelay(String text, int chunkSize, long chunkDelayMs) {
        return new MockLlmClient(split(text, chunkSize), chunkDelayMs, null, DEFAULT_EXECUTOR);
    }

    public static MockLlmClient failing(Throwable failure) {
        return new MockLlmClient(List.of(), 0, failure, DEFAULT_EXECUTOR);
    }

    @Override
    public StreamCancellationHandle streamChat(ChatRequest request, StreamCallback callback) {
        DefaultStreamCancellationHandle handle = new DefaultStreamCancellationHandle();
        executor.execute(() -> {
            try {
                if (failure != null) {
                    callback.onError(failure);
                    return;
                }
                for (String chunk : chunks) {
                    if (handle.isCancelled()) {
                        return;
                    }
                    if (chunkDelayMs > 0) {
                        Thread.sleep(chunkDelayMs);
                    }
                    if (handle.isCancelled()) {
                        return;
                    }
                    callback.onContent(chunk);
                }
                if (!handle.isCancelled()) {
                    callback.onComplete();
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } catch (RuntimeException e) {
                if (!handle.isCancelled()) {
                    callback.onError(e);
                }
            }
        });
        return handle;
    }

    private static List<String> split(String text, int chunkSize) {
        List<String> result = new ArrayList<>();
        for (int i = 0; i < text.length(); i += chunkSize) {
            result.add(text.substring(i, Math.min(text.length(), i + chunkSize)));
        }
        return result;
    }
}
