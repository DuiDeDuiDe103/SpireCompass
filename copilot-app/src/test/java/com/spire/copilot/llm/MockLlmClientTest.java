package com.spire.copilot.llm;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

class MockLlmClientTest {

    private static final ChatRequest REQUEST = ChatRequest.of(List.of(ChatMessage.user("test")));

    @Test
    void streamsAllChunksInOrderThenCompletes() throws Exception {
        MockLlmClient client = MockLlmClient.of("stable-clear-rec", 6);
        List<String> deltas = new CopyOnWriteArrayList<>();
        CountDownLatch done = new CountDownLatch(1);

        client.streamChat(REQUEST, new StreamCallback() {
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

        assertThat(done.await(5, TimeUnit.SECONDS)).isTrue();
        assertThat(String.join("", deltas)).isEqualTo("stable-clear-rec");
        assertThat(deltas).hasSize(3);
    }

    @Test
    void cancellationStopsFurtherEvents() throws Exception {
        MockLlmClient client = MockLlmClient.withDelay("aaaaaaaaaa", 1, 50);
        List<String> deltas = new CopyOnWriteArrayList<>();
        CountDownLatch firstDelta = new CountDownLatch(1);
        CountDownLatch completed = new CountDownLatch(1);

        StreamCancellationHandle handle = client.streamChat(REQUEST, new StreamCallback() {
            @Override
            public void onContent(String delta) {
                deltas.add(delta);
                firstDelta.countDown();
            }

            @Override
            public void onComplete() {
                completed.countDown();
            }

            @Override
            public void onError(Throwable error) {
            }
        });

        assertThat(firstDelta.await(5, TimeUnit.SECONDS)).isTrue();
        handle.cancel();
        int countAtCancel = deltas.size();

        Thread.sleep(300);
        assertThat(deltas.size()).isEqualTo(countAtCancel);
        assertThat(completed.getCount()).isEqualTo(1);
        assertThat(handle.isCancelled()).isTrue();
    }

    @Test
    void failureIsDeliveredViaOnError() throws Exception {
        RuntimeException boom = new RuntimeException("model unavailable");
        MockLlmClient client = MockLlmClient.failing(boom);
        AtomicReference<Throwable> error = new AtomicReference<>();
        CountDownLatch done = new CountDownLatch(1);

        client.streamChat(REQUEST, new StreamCallback() {
            @Override
            public void onContent(String delta) {
            }

            @Override
            public void onComplete() {
            }

            @Override
            public void onError(Throwable e) {
                error.set(e);
                done.countDown();
            }
        });

        assertThat(done.await(5, TimeUnit.SECONDS)).isTrue();
        assertThat(error.get()).isSameAs(boom);
    }
}
