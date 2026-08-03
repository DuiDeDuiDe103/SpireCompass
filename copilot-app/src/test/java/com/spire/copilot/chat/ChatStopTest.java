package com.spire.copilot.chat;

import static org.assertj.core.api.Assertions.assertThat;

import com.spire.copilot.llm.MockLlmClient;
import java.io.IOException;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.awaitility.Awaitility;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

class ChatStopTest {

    /** Captures SSE event blocks instead of writing to a real connection. */
    static class CapturingEmitter extends SseEmitter {

        final List<String> blocks = new CopyOnWriteArrayList<>();

        @Override
        public void send(SseEventBuilder builder) throws IOException {
            StringBuilder sb = new StringBuilder();
            builder.build().forEach(part -> sb.append(String.valueOf(part.getData())));
            blocks.add(sb.toString());
        }

        List<String> eventsNamed(String name) {
            return blocks.stream().filter(b -> b.contains("event:" + name)).toList();
        }
    }

    @Test
    void stopTaskHaltsDeltasAndEmitsInterruptedFinish() throws Exception {
        MockLlmClient slowClient = MockLlmClient.withDelay("0123456789abcdef", 1, 60);
        ChatService service = new ChatService(slowClient, new StreamTaskManager(),
                Executors.newSingleThreadExecutor());
        CapturingEmitter emitter = new CapturingEmitter();

        String taskId = service.streamChat("分析当前局面", null, emitter);

        Awaitility.waitAtMost(5, TimeUnit.SECONDS)
                .until(() -> !emitter.eventsNamed("message").isEmpty());
        service.stopTask(taskId);

        Awaitility.waitAtMost(5, TimeUnit.SECONDS)
                .until(() -> !emitter.eventsNamed("done").isEmpty());

        int deltasAtDone = emitter.eventsNamed("message").size();
        Thread.sleep(400);
        assertThat(emitter.eventsNamed("message")).hasSize(deltasAtDone);
        assertThat(deltasAtDone).isLessThan(16);
        assertThat(emitter.eventsNamed("finish")).hasSize(1);
        assertThat(emitter.eventsNamed("finish").get(0)).contains("INTERRUPTED");
        assertThat(emitter.eventsNamed("finish").get(0)).doesNotContain("NORMAL");
        assertThat(emitter.blocks.get(0)).contains("event:meta");
    }

    @Test
    void stopUnknownTaskReturnsFalse() {
        ChatService service = new ChatService(MockLlmClient.of("x", 1), new StreamTaskManager(),
                Executors.newSingleThreadExecutor());
        assertThat(service.stopTask("no-such-task")).isFalse();
    }
}
