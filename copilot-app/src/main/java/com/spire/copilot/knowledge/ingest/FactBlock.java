package com.spire.copilot.knowledge.ingest;

import java.util.List;

/** One parsed unit of a fact document before chunking. */
public record FactBlock(List<String> headingPath, String text, String entityId, String entityType) {

    public static FactBlock text(List<String> headingPath, String text) {
        return new FactBlock(headingPath, text, null, null);
    }
}
