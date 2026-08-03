package com.spire.copilot.knowledge.ingest;

/** Final chunk ready for embedding. embeddingText prepends the heading path. */
public record FactChunk(int chunkIndex, String content, String embeddingText, String contentHash,
        String headingPath, String entityId, String entityType) {
}
