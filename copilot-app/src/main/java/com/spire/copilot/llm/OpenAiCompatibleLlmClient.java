package com.spire.copilot.llm;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.spire.copilot.config.LlmProperties;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * OpenAI-compatible streaming client (works with OpenAI, DashScope-compat,
 * Ollama /v1, vLLM etc.). Uses JDK HttpClient only.
 */
public class OpenAiCompatibleLlmClient implements LlmClient {

    private static final Logger log = LoggerFactory.getLogger(OpenAiCompatibleLlmClient.class);
    private static final String DONE_MARKER = "[DONE]";

    private static final Executor STREAM_EXECUTOR = Executors.newCachedThreadPool(r -> {
        Thread t = new Thread(r, "llm-stream-reader");
        t.setDaemon(true);
        return t;
    });

    private final LlmProperties properties;
    private final HttpClient httpClient;
    private final ObjectMapper objectMapper;

    public OpenAiCompatibleLlmClient(LlmProperties properties) {
        this(properties, HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build(),
                new ObjectMapper());
    }

    public OpenAiCompatibleLlmClient(LlmProperties properties, HttpClient httpClient, ObjectMapper objectMapper) {
        this.properties = properties;
        this.httpClient = httpClient;
        this.objectMapper = objectMapper;
    }

    @Override
    public StreamCancellationHandle streamChat(ChatRequest request, StreamCallback callback) {
        DefaultStreamCancellationHandle handle = new DefaultStreamCancellationHandle();
        HttpRequest httpRequest = buildHttpRequest(request);
        CompletableFuture<HttpResponse<InputStream>> future =
                httpClient.sendAsync(httpRequest, HttpResponse.BodyHandlers.ofInputStream());

        handle.onCancel(() -> {
            future.cancel(true);
            log.debug("llm stream cancelled");
        });

        STREAM_EXECUTOR.execute(() -> consume(future, handle, callback));
        return handle;
    }

    private HttpRequest buildHttpRequest(ChatRequest request) {
        ObjectNode body = objectMapper.createObjectNode();
        body.put("model", properties.getModel());
        body.put("stream", true);
        body.put("temperature", request.temperature());
        ArrayNode messages = body.putArray("messages");
        for (ChatMessage message : request.messages()) {
            ObjectNode m = messages.addObject();
            m.put("role", message.role());
            m.put("content", message.content());
        }
        String url = properties.getBaseUrl().replaceAll("/+$", "") + "/chat/completions";
        return HttpRequest.newBuilder(URI.create(url))
                .timeout(Duration.ofMillis(properties.getTimeoutMs()))
                .header("Content-Type", "application/json")
                .header("Authorization", "Bearer " + properties.getApiKey())
                .POST(HttpRequest.BodyPublishers.ofString(body.toString(), StandardCharsets.UTF_8))
                .build();
    }

    private void consume(CompletableFuture<HttpResponse<InputStream>> future,
            DefaultStreamCancellationHandle handle, StreamCallback callback) {
        try {
            HttpResponse<InputStream> response = future.get(properties.getTimeoutMs(), TimeUnit.MILLISECONDS);
            if (handle.isCancelled()) {
                closeQuietly(response.body());
                return;
            }
            if (response.statusCode() / 100 != 2) {
                String snippet = readErrorSnippet(response.body());
                callback.onError(new IOException("LLM HTTP " + response.statusCode() + ": " + snippet));
                return;
            }
            handle.onCancel(() -> closeQuietly(response.body()));
            try (BufferedReader reader =
                    new BufferedReader(new InputStreamReader(response.body(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    if (handle.isCancelled()) {
                        return;
                    }
                    if (!line.startsWith("data:")) {
                        continue;
                    }
                    String data = line.substring(5).trim();
                    if (DONE_MARKER.equals(data)) {
                        break;
                    }
                    String delta = extractDelta(data);
                    if (delta != null && !delta.isEmpty()) {
                        callback.onContent(delta);
                    }
                }
            }
            if (!handle.isCancelled()) {
                callback.onComplete();
            }
        } catch (CancellationException e) {
            // cancelled before response arrived; nothing to report
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (Exception e) {
            if (!handle.isCancelled()) {
                callback.onError(e);
            }
        }
    }

    private String extractDelta(String data) throws IOException {
        JsonNode node = objectMapper.readTree(data);
        JsonNode delta = node.at("/choices/0/delta/content");
        return delta.isMissingNode() || delta.isNull() ? null : delta.asText();
    }

    private static String readErrorSnippet(InputStream body) {
        try (body) {
            byte[] bytes = body.readNBytes(512);
            return new String(bytes, StandardCharsets.UTF_8);
        } catch (IOException e) {
            return "<unreadable body>";
        }
    }

    private static void closeQuietly(InputStream stream) {
        if (stream == null) {
            return;
        }
        try {
            stream.close();
        } catch (IOException ignored) {
            // closing to unblock the reader; nothing to report
        }
    }
}
