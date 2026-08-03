package com.spire.copilot.llm;

import java.util.List;

public record ChatRequest(List<ChatMessage> messages, double temperature) {

    public static ChatRequest of(List<ChatMessage> messages) {
        return new ChatRequest(messages, 0.3);
    }
}
