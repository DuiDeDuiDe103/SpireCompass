package com.spire.copilot.chat;

import com.spire.copilot.llm.ChatMessage;
import com.spire.copilot.llm.ChatRequest;
import com.spire.copilot.llm.DefaultStreamCancellationHandle;
import com.spire.copilot.llm.LlmClient;
import com.spire.copilot.llm.StreamCallback;
import com.spire.copilot.llm.StreamCancellationHandle;
import com.spire.copilot.stream.SseEvents;
import com.spire.copilot.stream.SseWriter;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicReference;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/**
 * Stage 1 chat pipeline: memory/retrieval/MCP are not wired yet. Guarantees:
 * every path ends with done; cancellation suppresses all further writes.
 */
@Service
public class ChatService {

    private static final Logger log = LoggerFactory.getLogger(ChatService.class);

    static final String SYSTEM_PROMPT = """
            你是《杀戮尖塔 1》策略副驾驶，不是自动代打。玩家拥有最终决策权。
            只基于当前状态和检索到的知识证据作答；不确定时明确说明并降低置信度。
            """;

    private final LlmClient llmClient;
    private final StreamTaskManager taskManager;
    private final Executor chatExecutor;

    public ChatService(LlmClient llmClient, StreamTaskManager taskManager,
            @Qualifier("chatExecutor") Executor chatExecutor) {
        this.llmClient = llmClient;
        this.taskManager = taskManager;
        this.chatExecutor = chatExecutor;
    }

    public String streamChat(String question, String conversationId, SseEmitter emitter) {
        String convId = StringUtils.hasText(conversationId) ? conversationId : UUID.randomUUID().toString();
        String taskId = UUID.randomUUID().toString();
        String messageId = UUID.randomUUID().toString();
        SseWriter writer = new SseWriter(emitter);

        DefaultStreamCancellationHandle handle = taskManager.register(taskId);
        writer.send("meta", new SseEvents.MetaPayload(convId, taskId));
        writer.onDisconnect(() -> taskManager.cancel(taskId));

        chatExecutor.execute(() -> runTask(taskId, messageId, question, writer, handle));
        return taskId;
    }

    public boolean stopTask(String taskId) {
        return taskManager.cancel(taskId);
    }

    private void runTask(String taskId, String messageId, String question, SseWriter writer,
            DefaultStreamCancellationHandle handle) {
        AtomicReference<StreamCancellationHandle> llmHandleRef = new AtomicReference<>();
        handle.onCancel(() -> {
            StreamCancellationHandle llmHandle = llmHandleRef.get();
            if (llmHandle != null) {
                llmHandle.cancel();
            }
            if (!writer.isClosed()) {
                writer.send("finish", new SseEvents.FinishPayload(messageId, null, "INTERRUPTED"));
                writer.send("done", SseEvents.DONE_DATA);
                writer.complete();
            }
            taskManager.unregister(taskId);
        });

        try {
            ChatRequest request = new ChatRequest(
                    List.of(ChatMessage.system(SYSTEM_PROMPT), ChatMessage.user(question)), 0.3);
            StreamCancellationHandle llmHandle = llmClient.streamChat(request,
                    new LlmCallback(taskId, messageId, writer));
            llmHandleRef.set(llmHandle);
            if (handle.isCancelled()) {
                llmHandle.cancel();
            }
        } catch (RuntimeException e) {
            log.error("chat task failed taskId={}", taskId, e);
            if (!handle.isCancelled() && !writer.isClosed()) {
                sendErrorAndDone(writer, "CHAT_ERROR", "处理失败，请稍后重试");
            }
            taskManager.unregister(taskId);
        }
    }

    private void sendErrorAndDone(SseWriter writer, String code, String message) {
        writer.send("error", new SseEvents.ErrorPayload(code, message));
        writer.send("done", SseEvents.DONE_DATA);
        writer.complete();
    }

    private final class LlmCallback implements StreamCallback {

        private final String taskId;
        private final String messageId;
        private final SseWriter writer;

        private LlmCallback(String taskId, String messageId, SseWriter writer) {
            this.taskId = taskId;
            this.messageId = messageId;
            this.writer = writer;
        }

        private boolean suppressed() {
            return taskManager.isCancelled(taskId) || writer.isClosed();
        }

        @Override
        public void onContent(String delta) {
            if (suppressed()) {
                return;
            }
            writer.send("message", new SseEvents.MessageDelta(delta));
        }

        @Override
        public void onComplete() {
            if (suppressed()) {
                return;
            }
            writer.send("finish", new SseEvents.FinishPayload(messageId, null, "NORMAL"));
            writer.send("done", SseEvents.DONE_DATA);
            writer.complete();
            taskManager.unregister(taskId);
        }

        @Override
        public void onError(Throwable error) {
            log.error("model stream failed taskId={}", taskId, error);
            if (suppressed()) {
                return;
            }
            sendErrorAndDone(writer, "MODEL_ERROR", "模型服务暂时不可用，请稍后重试");
            taskManager.unregister(taskId);
        }
    }
}
