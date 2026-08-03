package com.spire.copilot.web;

import com.spire.copilot.chat.ChatService;
import java.util.Map;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

@RestController
public class ChatController {

    private static final long SSE_TIMEOUT_MS = 300_000L;

    private final ChatService chatService;

    public ChatController(ChatService chatService) {
        this.chatService = chatService;
    }

    @GetMapping(path = "/api/chat/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter stream(@RequestParam("question") String question,
            @RequestParam(value = "conversationId", required = false) String conversationId) {
        SseEmitter emitter = new SseEmitter(SSE_TIMEOUT_MS);
        chatService.streamChat(question, conversationId, emitter);
        return emitter;
    }

    @PostMapping("/api/chat/stop")
    public Map<String, Object> stop(@RequestParam("taskId") String taskId) {
        boolean stopped = chatService.stopTask(taskId);
        return Map.of("taskId", taskId, "stopped", stopped);
    }
}
