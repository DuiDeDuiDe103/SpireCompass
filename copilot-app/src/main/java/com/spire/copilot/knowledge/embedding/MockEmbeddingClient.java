package com.spire.copilot.knowledge.embedding;

import com.spire.copilot.web.ClientRequestException;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.List;

/** Deterministic offline embedding client: SHA-256 seeded, unit-normalized vectors. */
public class MockEmbeddingClient implements EmbeddingClient {

    private final int dimensions;

    public MockEmbeddingClient() {
        this(1536);
    }

    public MockEmbeddingClient(int dimensions) {
        if (dimensions <= 0) {
            throw new IllegalArgumentException("dimensions must be positive");
        }
        this.dimensions = dimensions;
    }

    @Override
    public int dimensions() {
        return dimensions;
    }

    @Override
    public List<float[]> embed(List<String> texts) {
        if (texts == null) {
            throw new ClientRequestException("texts must not be null");
        }
        List<float[]> vectors = new ArrayList<>(texts.size());
        for (String text : texts) {
            if (text == null || text.isBlank()) {
                throw new ClientRequestException("embedding text must not be blank");
            }
            vectors.add(vectorFor(text));
        }
        return vectors;
    }

    private float[] vectorFor(String text) {
        float[] vector = new float[dimensions];
        MessageDigest digest;
        try {
            digest = MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
        int filled = 0;
        int counter = 0;
        while (filled < dimensions) {
            digest.reset();
            digest.update(text.getBytes(StandardCharsets.UTF_8));
            digest.update((byte) (counter & 0xff));
            digest.update((byte) ((counter >> 8) & 0xff));
            byte[] bytes = digest.digest();
            for (int i = 0; i + 3 < bytes.length && filled < dimensions; i += 4) {
                int bits = ((bytes[i] & 0xff) << 24)
                        | ((bytes[i + 1] & 0xff) << 16)
                        | ((bytes[i + 2] & 0xff) << 8)
                        | (bytes[i + 3] & 0xff);
                vector[filled++] = bits / (float) Integer.MAX_VALUE;
            }
            counter++;
        }
        double norm = 0.0;
        for (float value : vector) {
            norm += (double) value * value;
        }
        norm = Math.sqrt(norm);
        if (norm > 0) {
            for (int i = 0; i < vector.length; i++) {
                vector[i] = (float) (vector[i] / norm);
            }
        }
        return vector;
    }
}
