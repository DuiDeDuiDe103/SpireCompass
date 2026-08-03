package com.spire.copilot.knowledge.ingest;

import com.spire.copilot.web.ClientRequestException;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;

/** Splits parsed fact blocks into retrieval chunks with size budget, overlap and boundary backtracking. */
public class FactChunker {

    public static final int DEFAULT_MAX_CHARS = 1024;
    public static final int DEFAULT_OVERLAP = 128;
    private static final int TOLERANCE_MULTIPLIER = 3;

    private final int maxChars;
    private final int overlap;
    private final int minChars;

    public FactChunker() {
        this(DEFAULT_MAX_CHARS, DEFAULT_OVERLAP);
    }

    public FactChunker(int maxChars, int overlap) {
        if (maxChars <= 0 || overlap < 0 || overlap >= maxChars) {
            throw new IllegalArgumentException("invalid chunk budget: maxChars=" + maxChars + ", overlap=" + overlap);
        }
        this.maxChars = maxChars;
        this.overlap = overlap;
        this.minChars = maxChars / 4;
    }

    public List<FactChunk> chunk(List<FactBlock> blocks) {
        if (blocks == null || blocks.isEmpty()) {
            throw new ClientRequestException("document has no parsable content");
        }
        List<FactChunk> chunks = new ArrayList<>();
        StringBuilder buffer = new StringBuilder();
        List<String> currentPath = null;

        for (FactBlock block : blocks) {
            String text = block.text() == null ? "" : block.text().trim();
            if (text.isEmpty()) {
                continue;
            }
            List<String> path = block.headingPath() == null ? List.of() : block.headingPath();
            if (currentPath != null && !currentPath.equals(path) && buffer.length() > 0) {
                emit(chunks, currentPath, buffer.toString());
                buffer.setLength(0);
            }
            currentPath = path;
            append(chunks, buffer, currentPath, text);
        }
        if (buffer.length() > 0) {
            emit(chunks, currentPath, buffer.toString());
        }
        if (chunks.isEmpty()) {
            throw new ClientRequestException("document has no parsable content");
        }
        return chunks;
    }

    private void append(List<FactChunk> chunks, StringBuilder buffer, List<String> path, String text) {
        if (text.length() > maxChars) {
            if (buffer.length() > 0) {
                emit(chunks, path, buffer.toString());
                buffer.setLength(0);
            }
            for (String segment : splitLongText(text)) {
                emit(chunks, path, segment);
            }
            return;
        }
        if (buffer.length() > 0 && buffer.length() + 1 + text.length() > maxChars && buffer.length() >= minChars) {
            String tail = emit(chunks, path, buffer.toString());
            buffer.setLength(0);
            buffer.append(tail);
        }
        if (buffer.length() > 0) {
            buffer.append('\n');
        }
        buffer.append(text);
        if (buffer.length() > maxChars * TOLERANCE_MULTIPLIER) {
            String tail = emit(chunks, path, buffer.toString());
            buffer.setLength(0);
            buffer.append(tail);
        }
    }

    private List<String> splitLongText(String text) {
        List<String> segments = new ArrayList<>();
        int start = 0;
        while (text.length() - start > maxChars) {
            int end = findBoundary(text, start, start + maxChars);
            segments.add(text.substring(start, end));
            start = Math.max(start + 1, end - overlap);
        }
        segments.add(text.substring(start));
        return segments;
    }

    private int findBoundary(String text, int start, int limit) {
        int newline = text.lastIndexOf('\n', limit - 1);
        if (newline > start + minChars) {
            return newline + 1;
        }
        for (String punct : new String[]{"。", "！", "？", ". ", "! ", "? "}) {
            int idx = text.lastIndexOf(punct, limit - 1);
            if (idx > start + minChars) {
                return idx + punct.length();
            }
        }
        return limit;
    }

    private String emit(List<FactChunk> chunks, List<String> path, String content) {
        String trimmed = content.trim();
        if (trimmed.isEmpty()) {
            return "";
        }
        String heading = String.join(" > ", path);
        String embeddingText = heading.isEmpty() ? trimmed : heading + "\n" + trimmed;
        chunks.add(new FactChunk(
                chunks.size(),
                trimmed,
                embeddingText,
                sha256(trimmed),
                heading.isEmpty() ? null : heading,
                null,
                null));
        return trimmed.length() <= overlap ? trimmed : trimmed.substring(trimmed.length() - overlap);
    }

    private static String sha256(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(value.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }
}
