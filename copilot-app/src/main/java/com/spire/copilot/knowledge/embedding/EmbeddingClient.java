package com.spire.copilot.knowledge.embedding;

import java.util.List;

/** Turns texts into fixed-dimension vectors; implementations must be deterministic per text. */
public interface EmbeddingClient {

    int dimensions();

    List<float[]> embed(List<String> texts);
}
