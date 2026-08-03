package com.spire.copilot.web;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.spire.copilot.chat.ChatService;
import com.spire.copilot.chat.StreamTaskManager;
import com.spire.copilot.llm.MockLlmClient;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class ChatStreamMvcTest {

    private MockMvc mockMvcWith(MockLlmClient client) {
        ChatService service = new ChatService(client, new StreamTaskManager(),
                Executors.newSingleThreadExecutor());
        return MockMvcBuilders.standaloneSetup(new ChatController(service)).build();
    }

    private String runStreamToCompletion(MockMvc mockMvc, String question) throws Exception {
        MvcResult mvcResult = mockMvc.perform(get("/api/chat/stream")
                        .param("question", question)
                        .accept(MediaType.TEXT_EVENT_STREAM))
                .andExpect(request().asyncStarted())
                .andReturn();
        mvcResult.getAsyncResult(10_000);
        return mockMvc.perform(asyncDispatch(mvcResult))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
    }

    @Test
    void normalPathEmitsMetaMessageFinishDoneInOrder() throws Exception {
        MockMvc mockMvc = mockMvcWith(MockLlmClient.of("stable clear build", 4));

        String body = runStreamToCompletion(mockMvc, "铁甲战士开局怎么选");

        int meta = body.indexOf("event:meta");
        int message = body.indexOf("event:message");
        int finish = body.indexOf("event:finish");
        int done = body.indexOf("event:done");
        org.assertj.core.api.Assertions.assertThat(meta).isZero();
        org.assertj.core.api.Assertions.assertThat(message).isGreaterThan(meta);
        org.assertj.core.api.Assertions.assertThat(finish).isGreaterThan(message);
        org.assertj.core.api.Assertions.assertThat(done).isGreaterThan(finish);
        // deltas arrive chunked at 4 chars: "stab" / "le c" / "lear" / " bui" / "ld"
        org.assertj.core.api.Assertions.assertThat(body)
                .contains("\"delta\":\"stab\"", "\"delta\":\"le c\"", "\"delta\":\"lear\"", "\"delta\":\" bui\"", "\"delta\":\"ld\"");
        org.assertj.core.api.Assertions.assertThat(body).contains("\"conversationId\"");
        org.assertj.core.api.Assertions.assertThat(body).contains("NORMAL");
    }

    @Test
    void modelFailureEmitsErrorThenDone() throws Exception {
        MockMvc mockMvc = mockMvcWith(MockLlmClient.failing(new RuntimeException("model down")));

        String body = runStreamToCompletion(mockMvc, "任意问题");

        int meta = body.indexOf("event:meta");
        int error = body.indexOf("event:error");
        int done = body.indexOf("event:done");
        org.assertj.core.api.Assertions.assertThat(meta).isZero();
        org.assertj.core.api.Assertions.assertThat(error).isGreaterThan(meta);
        org.assertj.core.api.Assertions.assertThat(done).isGreaterThan(error);
        org.assertj.core.api.Assertions.assertThat(body).contains("MODEL_ERROR");
        org.assertj.core.api.Assertions.assertThat(body).doesNotContain("event:finish");
        org.assertj.core.api.Assertions.assertThat(body).doesNotContain("event:message");
    }

    @Test
    void contentTypeIsEventStream() throws Exception {
        MockMvc mockMvc = mockMvcWith(MockLlmClient.of("ok", 2));

        MvcResult mvcResult = mockMvc.perform(get("/api/chat/stream")
                        .param("question", "q")
                        .accept(MediaType.TEXT_EVENT_STREAM))
                .andExpect(request().asyncStarted())
                .andReturn();
        mvcResult.getAsyncResult(10_000);
        mockMvc.perform(asyncDispatch(mvcResult))
                .andExpect(content().contentTypeCompatibleWith(MediaType.TEXT_EVENT_STREAM));
    }
}
