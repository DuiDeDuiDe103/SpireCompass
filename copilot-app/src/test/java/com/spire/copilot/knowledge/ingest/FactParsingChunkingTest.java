package com.spire.copilot.knowledge.ingest;

import com.spire.copilot.web.ClientRequestException;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class FactParsingChunkingTest {

    private final MarkdownFactParser markdownParser = new MarkdownFactParser();
    private final JsonFactParser jsonParser = new JsonFactParser();
    private final TxtFactParser txtParser = new TxtFactParser();

    @Test
    void markdownParserTracksHeadingPathAndBlockTypes() {
        String md = """
                # Characters
                Intro text.

                ## Silent
                - card: strike

                | name | cost |
                |------|------|
                | Defend | 1 |

                ## Ironclad
                Text2.
                """;
        List<FactBlock> blocks = markdownParser.parse(md);

        assertThat(blocks).hasSize(4);
        assertThat(blocks.get(0).headingPath()).containsExactly("Characters");
        assertThat(blocks.get(0).text()).isEqualTo("Intro text.");
        assertThat(blocks.get(1).headingPath()).containsExactly("Characters", "Silent");
        assertThat(blocks.get(1).text()).contains("card: strike");
        assertThat(blocks.get(2).headingPath()).containsExactly("Characters", "Silent");
        assertThat(blocks.get(2).text()).contains("Defend");
        assertThat(blocks.get(3).headingPath()).containsExactly("Characters", "Ironclad");
        assertThat(blocks.get(3).text()).isEqualTo("Text2.");
    }

    @Test
    void chunkerPrefixesEmbeddingTextWithHeadingPath() {
        List<FactBlock> blocks = markdownParser.parse("# Characters\n\n## Ironclad\nText2.");
        List<FactChunk> chunks = new FactChunker().chunk(blocks);

        assertThat(chunks).hasSize(1);
        FactChunk chunk = chunks.get(0);
        assertThat(chunk.headingPath()).isEqualTo("Characters > Ironclad");
        assertThat(chunk.embeddingText()).startsWith("Characters > Ironclad\n");
        assertThat(chunk.content()).isEqualTo("Text2.");
        assertThat(chunk.contentHash()).hasSize(64);
    }

    @Test
    void chunkerFlushesOnHeadingChange() {
        FactChunker chunker = new FactChunker();
        List<FactChunk> chunks = chunker.chunk(List.of(
                FactBlock.text(List.of("A"), "short a"),
                FactBlock.text(List.of("B"), "short b")));

        assertThat(chunks).hasSize(2);
        assertThat(chunks.get(0).headingPath()).isEqualTo("A");
        assertThat(chunks.get(1).headingPath()).isEqualTo("B");
    }

    @Test
    void chunkerBacktracksToLineBoundaryOnLongText() {
        String line = "alpha beta gamma delta epsilon";
        String text = (line + "\n").repeat(10);
        FactChunker chunker = new FactChunker(100, 20);

        List<FactChunk> chunks = chunker.chunk(List.of(FactBlock.text(List.of(), text)));

        assertThat(chunks).hasSizeGreaterThan(2);
        for (FactChunk chunk : chunks) {
            assertThat(chunk.content().length()).isLessThanOrEqualTo(100);
            assertThat(chunk.content()).endsWith("epsilon");
        }
    }

    @Test
    void chunkerKeepsOverlapBetweenLongTextSegments() {
        String text = "x".repeat(500);
        FactChunker chunker = new FactChunker(100, 20);

        List<FactChunk> chunks = chunker.chunk(List.of(FactBlock.text(List.of(), text)));

        assertThat(chunks).hasSizeGreaterThan(3);
        for (int i = 1; i < chunks.size(); i++) {
            String head = chunks.get(i).content();
            String previous = chunks.get(i - 1).content();
            int overlapLen = Math.min(20, Math.min(head.length(), previous.length()));
            assertThat(previous).endsWith(head.substring(0, overlapLen));
        }
    }

    @Test
    void jsonParserFlattensEntriesAndCapturesEntityFields() {
        String json = """
                [
                  {"id": "relic-001", "type": "relic", "name": "Burning Blood", "effect": "Heal 6 HP after combat"},
                  {"entityId": "card-defend", "entityType": "card", "name": "Defend", "cost": 1, "tags": ["block"]}
                ]
                """;
        List<FactBlock> blocks = jsonParser.parse(json);

        assertThat(blocks).hasSize(2);
        assertThat(blocks.get(0).entityId()).isEqualTo("relic-001");
        assertThat(blocks.get(0).entityType()).isEqualTo("relic");
        assertThat(blocks.get(0).text()).contains("name: Burning Blood", "effect: Heal 6 HP after combat");
        assertThat(blocks.get(0).text()).doesNotContain("id:", "type:");
        assertThat(blocks.get(1).entityId()).isEqualTo("card-defend");
        assertThat(blocks.get(1).entityType()).isEqualTo("card");
        assertThat(blocks.get(1).text()).contains("cost: 1", "tags: [\"block\"]");
    }

    @Test
    void jsonParserRejectsInvalidJson() {
        assertThatThrownBy(() -> jsonParser.parse("{broken"))
                .isInstanceOf(ClientRequestException.class);
        assertThatThrownBy(() -> jsonParser.parse("\"just a string\""))
                .isInstanceOf(ClientRequestException.class);
    }

    @Test
    void txtParserSplitsOnBlankLines() {
        List<FactBlock> blocks = txtParser.parse("para one.\n\npara two line1\nline2\n\n\npara three");

        assertThat(blocks).hasSize(3);
        assertThat(blocks.get(0).text()).isEqualTo("para one.");
        assertThat(blocks.get(1).text()).isEqualTo("para two line1\nline2");
        assertThat(blocks.get(2).text()).isEqualTo("para three");
    }

    @Test
    void chunkerRejectsEmptyContent() {
        FactChunker chunker = new FactChunker();

        assertThatThrownBy(() -> chunker.chunk(List.of()))
                .isInstanceOf(ClientRequestException.class);
        assertThatThrownBy(() -> chunker.chunk(List.of(FactBlock.text(List.of(), "   "))))
                .isInstanceOf(ClientRequestException.class);
        assertThat(markdownParser.parse("   \n\t ")).isEmpty();
        assertThat(txtParser.parse(null)).isEmpty();
    }
}
