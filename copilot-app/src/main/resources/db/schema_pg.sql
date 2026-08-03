-- SpireCompass vector schema (PostgreSQL 16 + pgvector). Executed by
-- docker-entrypoint in compose, or manually: psql -f schema_pg.sql
CREATE EXTENSION IF NOT EXISTS vector;

-- Dimension must match copilot.embedding.dimension (validated at startup).
CREATE TABLE IF NOT EXISTS knowledge_chunk_vector (
    chunk_id          VARCHAR(32)  NOT NULL PRIMARY KEY,
    knowledge_base_id VARCHAR(32)  NOT NULL,
    document_id       VARCHAR(32)  NOT NULL,
    chunk_index       INT          NOT NULL,
    entity_id         VARCHAR(128) NULL,
    entity_type       VARCHAR(32)  NULL,
    content           TEXT         NOT NULL,
    content_hash      CHAR(64)     NOT NULL,
    metadata          JSONB        NULL,
    embedding         vector(1536) NOT NULL,
    enabled           BOOLEAN      NOT NULL DEFAULT TRUE,
    game_version      VARCHAR(32)  NULL,
    character         VARCHAR(32)  NULL,
    language          VARCHAR(16)  NULL,
    created_at        TIMESTAMPTZ  NOT NULL DEFAULT now()
);

CREATE INDEX IF NOT EXISTS idx_kcv_document ON knowledge_chunk_vector (document_id);
CREATE INDEX IF NOT EXISTS idx_kcv_kb ON knowledge_chunk_vector (knowledge_base_id);
CREATE INDEX IF NOT EXISTS idx_kcv_entity ON knowledge_chunk_vector (entity_type, entity_id);
CREATE INDEX IF NOT EXISTS idx_kcv_filter ON knowledge_chunk_vector (game_version, character);
-- Personal-scale data: HNSW is pgvector-native, balanced build/query cost and
-- supports pre-filtering with iterative scan; cosine matches query-side L2 normalization.
CREATE INDEX IF NOT EXISTS idx_kcv_embedding_hnsw
    ON knowledge_chunk_vector USING hnsw (embedding vector_cosine_ops);
