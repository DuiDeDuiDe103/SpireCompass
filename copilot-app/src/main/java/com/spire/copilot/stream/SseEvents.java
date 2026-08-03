package com.spire.copilot.stream;

import java.util.List;

/** SSE event payloads. Sources travel with the finish event, never standalone. */
public final class SseEvents {

    public record MetaPayload(String conversationId, String taskId) {
    }

    public record MessageDelta(String delta) {
    }

    public record FinishPayload(String messageId, List<SourceRef> sources, String status) {
    }

    public record SourceRef(int index, String documentId, String title, String excerpt) {
    }

    public record ErrorPayload(String code, String message) {
    }

    public static final String DONE_DATA = "[DONE]";

    private SseEvents() {
    }
}
