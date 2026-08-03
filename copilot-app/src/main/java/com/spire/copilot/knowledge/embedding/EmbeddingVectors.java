package com.spire.copilot.knowledge.embedding;

/** Vector shape guards shared by embedding producers and the vector store. */
public final class EmbeddingVectors {

    private EmbeddingVectors() {
    }

    public static float[] requireDimensions(float[] vector, int expected) {
        if (vector == null) {
            throw new IllegalArgumentException("embedding vector is null");
        }
        if (vector.length != expected) {
            throw new IllegalArgumentException(
                    "embedding dimension mismatch: expected " + expected + " but got " + vector.length);
        }
        return vector;
    }
}
