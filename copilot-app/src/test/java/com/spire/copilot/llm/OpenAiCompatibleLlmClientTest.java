package com.spire.copilot.llm;

import static org.assertj.core.api.Assertions.assertThat;

import com.spire.copilot.config.LlmProperties;
import com.sun.net.httpserver.HttpServer;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Verifies SSE parsing against a local JDK HttpServer stub; no paid API. */
class OpenAiCompatibleLlmClientTest {

    private static final ChatRequest REQUEST = ChatRequest.of(List.of(ChatMessage.user("hi")));

    private HttpServer server;
    private LlmProperties properties;

    @BeforeEach
    void startServer() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.start();
        properties = new LlmProperties();
        properties.setBaseUrl("http://127.0.0.1:" + server.getAddress().getPort() + "/v1");
        properties.setApiKey("test-key");
        properties.setModel("stub-model");
        properties.setTimeoutMs(10_000);
    }

    @AfterEach
    void stopServer() {
        server.stop(0);
    }

    private static String sseChunk(String content) {
        return "data: {\"choices\":[{\"delta\":{\"content\":\"" + content + "\"}}]}\n\n";
    }

    @Test
    void parsesStreamChunksUntilDoneMarker() throws Exception {
        server.createContext("/v1/chat/completions", exchange -> {
            exchange.getResponseHeaders().set("Content-Type", "text/event-stream");
            exchange.sendResponseHeaders(200, 0);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(sseChunk("选").getBytes(StandardCharsets.UTF_8));
                os.write(sseChunk("稳定").getBytes(StandardCharsets.UTF_8));
                os.write("data: [DONE]\n\n".getBytes(StandardCharsets.UTF_8));
            }
        });

        List<String> deltas = new CopyOnWriteArrayList<>();
        CountDownLatch done = new CountDownLatch(1);
        new OpenAiCompatibleLlmClient(properties).streamChat(REQUEST, new StreamCallback() {
            @Override
            public void onContent(String delta) {
                deltas.add(delta);
            }

            @Override
            public void onComplete() {
                done.countDown();
            }

            @Override
            public void onError(Throwable error) {
                done.countDown();
            }
        });

        assertThat(done.await(10, TimeUnit.SECONDS)).isTrue();
        assertThat(String.join("", deltas)).isEqualTo("选稳定");
    }

    @Test
    void httpErrorIsReportedViaOnError() throws Exception {
        server.createContext("/v1/chat/completions", exchange -> {
            byte[] body = "quota exceeded".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(500, body.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(body);
            }
        });

        AtomicReference<Throwable> error = new AtomicReference<>();
        CountDownLatch done = new CountDownLatch(1);
        new OpenAiCompatibleLlmClient(properties).streamChat(REQUEST, new StreamCallback() {
            @Override
            public void onContent(String delta) {
            }

            @Override
            public void onComplete() {
                done.countDown();
            }

            @Override
            public void onError(Throwable e) {
                error.set(e);
                done.countDown();
            }
        });

        assertThat(done.await(10, TimeUnit.SECONDS)).isTrue();
        assertThat(error.get()).hasMessageContaining("500");
        assertThat(error.get()).hasMessageContaining("quota exceeded");
    }

    @Test
    void cancellationStopsReadingMidStream() throws Exception {
        server.createContext("/v1/chat/completions", exchange -> {
            exchange.getResponseHeaders().set("Content-Type", "text/event-stream");
            exchange.sendResponseHeaders(200, 0);
            try (OutputStream os = exchange.getResponseBody()) {
                for (int i = 0; i < 200; i++) {
                    os.write(sseChunk("x" + i).getBytes(StandardCharsets.UTF_8));
                    os.flush();
                    Thread.sleep(30);
                }
                os.write("data: [DONE]\n\n".getBytes(StandardCharsets.UTF_8));
            } catch (InterruptedException | java.io.IOException expected) {
                // client closed the connection after cancel
            }
        });

        List<String> deltas = new CopyOnWriteArrayList<>();
        CountDownLatch first = new CountDownLatch(1);
        CountDownLatch completed = new CountDownLatch(1);
        OpenAiCompatibleLlmClient client = new OpenAiCompatibleLlmClient(properties);
        StreamCancellationHandle handle = client.streamChat(REQUEST, new StreamCallback() {
            @Override
            public void onContent(String delta) {
                deltas.add(delta);
                first.countDown();
            }

            @Override
            public void onComplete() {
                completed.countDown();
            }

            @Override
            public void onError(Throwable error) {
            }
        });

        assertThat(first.await(10, TimeUnit.SECONDS)).isTrue();
        handle.cancel();
        Thread.sleep(200);
        int countAfterCancel = deltas.size();
        Thread.sleep(300);
        assertThat(deltas.size()).isLessThanOrEqualTo(countAfterCancel + 1);
        assertThat(completed.getCount()).isEqualTo(1);
    }
}
