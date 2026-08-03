package com.spire.copilot.stream;

import java.io.IOException;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Thread-safe SseEmitter wrapper. After close (client disconnect, timeout,
 * error or our own complete) every send becomes a no-op, so late results
 * can never write to a closed connection.
 */
public final class SseWriter {

    private final SseEmitter emitter;
    private final AtomicBoolean closed = new AtomicBoolean(false);

    public SseWriter(SseEmitter emitter) {
        this.emitter = emitter;
    }

    public void send(String eventName, Object payload) {
        if (closed.get()) {
            return;
        }
        try {
            emitter.send(SseEmitter.event().name(eventName).data(payload));
        } catch (IOException | IllegalStateException e) {
            markClosed();
        }
    }

    public void complete() {
        if (closed.compareAndSet(false, true)) {
            emitter.complete();
        }
    }

    public void completeWithError(Throwable error) {
        if (closed.compareAndSet(false, true)) {
            emitter.completeWithError(error);
        }
    }

    public boolean isClosed() {
        return closed.get();
    }

    /** Fires on client disconnect, timeout or transport error. */
    public void onDisconnect(Runnable action) {
        emitter.onTimeout(action);
        emitter.onError(t -> action.run());
    }

    private void markClosed() {
        closed.set(true);
    }
}
