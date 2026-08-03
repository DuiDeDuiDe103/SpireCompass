package com.spire.copilot.config;

import com.spire.copilot.knowledge.embedding.EmbeddingClient;
import com.spire.copilot.knowledge.embedding.MockEmbeddingClient;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
@EnableConfigurationProperties(EmbeddingProperties.class)
public class EmbeddingConfiguration {

    @Bean
    @ConditionalOnProperty(name = "copilot.embedding.type", havingValue = "mock", matchIfMissing = true)
    public EmbeddingClient mockEmbeddingClient(EmbeddingProperties properties) {
        return new MockEmbeddingClient(properties.getDimension());
    }
}
