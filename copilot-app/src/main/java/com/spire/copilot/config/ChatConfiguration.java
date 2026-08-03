package com.spire.copilot.config;

import com.spire.copilot.llm.LlmClient;
import com.spire.copilot.llm.MockLlmClient;
import com.spire.copilot.llm.OpenAiCompatibleLlmClient;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
@EnableConfigurationProperties(LlmProperties.class)
public class ChatConfiguration {

    @Bean(name = "chatExecutor")
    public Executor chatExecutor() {
        return Executors.newCachedThreadPool(r -> {
            Thread t = new Thread(r, "chat-task");
            t.setDaemon(true);
            return t;
        });
    }

    @Bean
    @ConditionalOnProperty(name = "copilot.llm.type", havingValue = "mock", matchIfMissing = true)
    public LlmClient mockLlmClient() {
        return MockLlmClient.of("这是 Mock LLM 的占位回答，尚未接入知识库。", 4);
    }

    @Bean
    @ConditionalOnProperty(name = "copilot.llm.type", havingValue = "openai")
    public LlmClient openAiCompatibleLlmClient(LlmProperties properties) {
        return new OpenAiCompatibleLlmClient(properties);
    }
}
