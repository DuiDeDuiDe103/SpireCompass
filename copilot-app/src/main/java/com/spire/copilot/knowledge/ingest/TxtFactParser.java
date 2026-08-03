package com.spire.copilot.knowledge.ingest;

import java.util.ArrayList;
import java.util.List;

/** Splits plain text into paragraph blocks on blank lines. */
public class TxtFactParser implements FactParser {

    @Override
    public List<FactBlock> parse(String text) {
        if (text == null || text.isBlank()) {
            return List.of();
        }
        List<FactBlock> blocks = new ArrayList<>();
        for (String paragraph : text.split("\\r?\\n\\s*\\r?\\n")) {
            String trimmed = paragraph.trim();
            if (!trimmed.isEmpty()) {
                blocks.add(FactBlock.text(List.of(), trimmed));
            }
        }
        return blocks;
    }
}
