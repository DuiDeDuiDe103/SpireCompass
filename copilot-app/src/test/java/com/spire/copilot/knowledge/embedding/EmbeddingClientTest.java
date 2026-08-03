package com.spire.copilot.knowledge.embedding;

import com.spire.copilot.web.ClientRequestException;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

class EmbeddingClientTest {

    private final MockEmbeddingClient client = new MockEmbeddingClient();

    @Test
    void producesDeterministicUnitVectorsWithSchemaDimension() {
        List<float[]> first = client.embed(List.of("Burning Blood heals 6 HP after combat"));
        List<float[]> second = client.embed(List.of("Burning Blood heals 6 HP after combat"));

        assertThat(client.dimensions()).isEqualTo(1536);
        assertThat(first).hasSize(1);
        assertThat(first.get(0)).containsExactly(second.get(0));

        double norm = 0.0;
        for (float value : first.get(0)) {
            norm += (double) value * value;
        }
        assertThat(Math.sqrt(norm)).isCloseTo(1.0, within(1e-4));
    }

    @Test
    void differentTextsProduceDifferentVectors() {
        List<float[]> vectors = client.embed(List.of("strike deals 6 damage", "defend gains 5 block"));

        assertThat(vectors.get(0)).isNotEqualTo(vectors.get(1));
    }

    @Test
    void batchKeepsOrderAndSize() {
        List<String> texts = List.of("fact one", "fact two", "fact three");

        List<float[]> vectors = client.embed(texts);

        assertThat(vectors).hasSize(3);
        assertThat(vectors.get(0)).containsExactly(client.embed(List.of("fact one")).get(0));
        assertThat(vectors.get(2)).containsExactly(client.embed(List.of("fact three")).get(0));
    }

    @Test
    void rejectsBlankInput() {
        assertThatThrownBy(() -> client.embed(List.of("ok", "   ")))
                .isInstanceOf(ClientRequestException.class);
        assertThatThrownBy(() -> client.embed(null))
                .isInstanceOf(ClientRequestException.class);
    }

    @Test
    void dimensionGuardRejectsMismatch() {
        float[] wrong = new float[768];

        assertThatThrownBy(() -> EmbeddingVectors.requireDimensions(wrong, 1536))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("768");
        assertThat(EmbeddingVectors.requireDimensions(new float[1536], 1536)).hasSize(1536);

        MockEmbeddingClient custom = new MockEmbeddingClient(8);
        assertThat(custom.embed(List.of("tiny")).get(0)).hasSize(8);
    }
}
