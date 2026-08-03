-- SpireCompass business schema (MySQL 8). Executed by docker-entrypoint in
-- compose, or manually: mysql -u root -p < schema_mysql.sql
CREATE DATABASE IF NOT EXISTS spire_copilot DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
USE spire_copilot;

CREATE TABLE IF NOT EXISTS knowledge_base (
    id           VARCHAR(32)  NOT NULL PRIMARY KEY,
    name         VARCHAR(128) NOT NULL,
    description  VARCHAR(512) NULL,
    enabled      TINYINT(1)   NOT NULL DEFAULT 1,
    created_at   DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at   DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP
) ENGINE = InnoDB;

CREATE TABLE IF NOT EXISTS knowledge_document (
    id                VARCHAR(32)   NOT NULL PRIMARY KEY,
    knowledge_base_id VARCHAR(32)   NOT NULL,
    original_filename VARCHAR(255)  NOT NULL,
    storage_path      VARCHAR(512)  NOT NULL,
    sha256            CHAR(64)      NOT NULL,
    format            VARCHAR(16)   NOT NULL,
    file_size         BIGINT        NOT NULL,
    game_version      VARCHAR(32)   NOT NULL,
    `character`       VARCHAR(32)   NOT NULL,
    `language`        VARCHAR(16)   NOT NULL,
    source_type       VARCHAR(32)   NOT NULL,
    source_url        VARCHAR(512)  NULL,
    source_license    VARCHAR(128)  NULL,
    status            VARCHAR(16)   NOT NULL DEFAULT 'UPLOADED',
    fail_stage        VARCHAR(16)   NULL,
    fail_reason       VARCHAR(1024) NULL,
    chunk_count       INT           NOT NULL DEFAULT 0,
    created_at        DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at        DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    KEY idx_kd_kb (knowledge_base_id),
    KEY idx_kd_status (status),
    UNIQUE KEY uk_kd_kb_sha (knowledge_base_id, sha256)
) ENGINE = InnoDB;

CREATE TABLE IF NOT EXISTS ingestion_task (
    id            VARCHAR(32)   NOT NULL PRIMARY KEY,
    document_id   VARCHAR(32)   NOT NULL,
    stage         VARCHAR(16)   NOT NULL,
    status        VARCHAR(16)   NOT NULL,
    retry_count   INT           NOT NULL DEFAULT 0,
    started_at    DATETIME      NULL,
    finished_at   DATETIME      NULL,
    error_summary VARCHAR(1024) NULL,
    created_at    DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP,
    KEY idx_it_doc (document_id)
) ENGINE = InnoDB;

CREATE TABLE IF NOT EXISTS conversation (
    id         VARCHAR(32)  NOT NULL PRIMARY KEY,
    title      VARCHAR(255) NULL,
    created_at DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP
) ENGINE = InnoDB;

CREATE TABLE IF NOT EXISTS chat_message (
    id              VARCHAR(32) NOT NULL PRIMARY KEY,
    conversation_id VARCHAR(32) NOT NULL,
    role            VARCHAR(16) NOT NULL,
    content         MEDIUMTEXT  NULL,
    task_id         VARCHAR(32) NULL,
    created_at      DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    KEY idx_cm_conv (conversation_id, created_at)
) ENGINE = InnoDB;
