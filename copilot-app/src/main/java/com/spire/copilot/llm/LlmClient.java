package com.spire.copilot.llm;

/**
 * Swappable LLM gateway. Production binds an OpenAI-compatible endpoint;
 * tests bind {@link MockLlmClient}. streamChat returns immediately and drives
 * the callback from a worker thread.
 */
public interface LlmClient {

    StreamCancellationHandle streamChat(ChatRequest request, StreamCallback callback);
}
