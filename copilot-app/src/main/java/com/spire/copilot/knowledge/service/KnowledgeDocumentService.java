package com.spire.copilot.knowledge.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.spire.copilot.config.StorageProperties;
import com.spire.copilot.knowledge.dao.entity.IngestionTaskDO;
import com.spire.copilot.knowledge.dao.entity.KnowledgeBaseDO;
import com.spire.copilot.knowledge.dao.entity.KnowledgeDocumentDO;
import com.spire.copilot.knowledge.dao.mapper.IngestionTaskMapper;
import com.spire.copilot.knowledge.dao.mapper.KnowledgeBaseMapper;
import com.spire.copilot.knowledge.dao.mapper.KnowledgeDocumentMapper;
import com.spire.copilot.knowledge.storage.LocalFileStorage;
import com.spire.copilot.web.ClientRequestException;
import com.spire.copilot.web.NotFoundException;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

/**
 * Fact document upload: validate, deduplicate, store locally under a
 * server-generated name, persist metadata with status UPLOADED and create
 * the matching ingestion task.
 */
@Service
public class KnowledgeDocumentService {

    static final Set<String> ALLOWED_FORMATS = Set.of("md", "markdown", "json", "txt");
    private static final byte[] UTF8_BOM = {(byte) 0xEF, (byte) 0xBB, (byte) 0xBF};

    private final KnowledgeBaseMapper knowledgeBaseMapper;
    private final KnowledgeDocumentMapper knowledgeDocumentMapper;
    private final IngestionTaskMapper ingestionTaskMapper;
    private final LocalFileStorage fileStorage;
    private final StorageProperties storageProperties;

    public KnowledgeDocumentService(KnowledgeBaseMapper knowledgeBaseMapper,
            KnowledgeDocumentMapper knowledgeDocumentMapper,
            IngestionTaskMapper ingestionTaskMapper,
            LocalFileStorage fileStorage, StorageProperties storageProperties) {
        this.knowledgeBaseMapper = knowledgeBaseMapper;
        this.knowledgeDocumentMapper = knowledgeDocumentMapper;
        this.ingestionTaskMapper = ingestionTaskMapper;
        this.fileStorage = fileStorage;
        this.storageProperties = storageProperties;
    }

    public record UploadMeta(String gameVersion, String character, String language,
            String sourceType, String sourceUrl, String sourceLicense, boolean autoIndex) {
    }

    public record UploadResult(String documentId, String taskId, String status, boolean duplicate) {
    }

    public UploadResult upload(String knowledgeBaseId, MultipartFile file, UploadMeta meta) {
        KnowledgeBaseDO kb = knowledgeBaseMapper.selectById(knowledgeBaseId);
        if (kb == null || !Boolean.TRUE.equals(kb.getEnabled())) {
            throw new NotFoundException("知识库不存在或未启用");
        }
        if (file == null || file.isEmpty()) {
            throw new ClientRequestException("文件不能为空");
        }
        requireText(meta.gameVersion(), "gameVersion");
        requireText(meta.character(), "character");
        requireText(meta.language(), "language");

        String filename = file.getOriginalFilename();
        if (!StringUtils.hasText(filename) || filename.contains("/") || filename.contains("\\")
                || filename.contains("\u0000")) {
            throw new ClientRequestException("非法文件名");
        }
        String format = extensionOf(filename);
        if (!ALLOWED_FORMATS.contains(format)) {
            throw new ClientRequestException("仅支持 md/markdown/json/txt");
        }

        byte[] bytes = readBytes(file);
        if (bytes.length > storageProperties.getMaxFileBytes()) {
            throw new ClientRequestException("文件超过大小限制");
        }
        validateUtf8(bytes);

        String sha256 = sha256Hex(bytes);
        KnowledgeDocumentDO existing = knowledgeDocumentMapper.selectOne(
                new QueryWrapper<KnowledgeDocumentDO>()
                        .eq("knowledge_base_id", knowledgeBaseId)
                        .eq("sha256", sha256)
                        .last("LIMIT 1"));
        if (existing != null) {
            return new UploadResult(existing.getId(), null, existing.getStatus(), true);
        }

        String docId = newId("doc");
        String storageKey = fileStorage.store(format, bytes);
        String taskId = null;
        try {
            KnowledgeDocumentDO doc = new KnowledgeDocumentDO();
            doc.setId(docId);
            doc.setKnowledgeBaseId(knowledgeBaseId);
            doc.setOriginalFilename(filename);
            doc.setStoragePath(storageKey);
            doc.setSha256(sha256);
            doc.setFormat(format);
            doc.setFileSize((long) bytes.length);
            doc.setGameVersion(meta.gameVersion());
            doc.setCharacter(meta.character());
            doc.setLanguage(meta.language());
            doc.setSourceType(StringUtils.hasText(meta.sourceType())
                    ? meta.sourceType() : "MANUAL_VERIFIED");
            doc.setSourceUrl(meta.sourceUrl());
            doc.setSourceLicense(meta.sourceLicense());
            doc.setStatus("UPLOADED");
            doc.setChunkCount(0);
            knowledgeDocumentMapper.insert(doc);

            taskId = newId("ingest");
            IngestionTaskDO task = new IngestionTaskDO();
            task.setId(taskId);
            task.setDocumentId(docId);
            task.setStage("UPLOADED");
            task.setStatus("PENDING");
            task.setRetryCount(0);
            ingestionTaskMapper.insert(task);
        } catch (RuntimeException e) {
            fileStorage.delete(storageKey);
            throw e;
        }
        if (meta.autoIndex()) {
            triggerIngestion(docId, taskId);
        }
        return new UploadResult(docId, taskId, "UPLOADED", false);
    }

    /** Wired to the ingestion state machine once parsing/chunking lands. */
    protected void triggerIngestion(String docId, String taskId) {
    }

    private static String newId(String prefix) {
        return prefix + "_" + UUID.randomUUID().toString().replace("-", "").substring(0, 20);
    }

    private static void requireText(String value, String field) {
        if (!StringUtils.hasText(value)) {
            throw new ClientRequestException(field + " 不能为空");
        }
    }

    private static String extensionOf(String filename) {
        int dot = filename.lastIndexOf('.');
        if (dot < 0 || dot == filename.length() - 1) {
            throw new ClientRequestException("仅支持 md/markdown/json/txt");
        }
        return filename.substring(dot + 1).toLowerCase(Locale.ROOT);
    }

    private static byte[] readBytes(MultipartFile file) {
        try {
            return file.getBytes();
        } catch (java.io.IOException e) {
            throw new ClientRequestException("文件读取失败");
        }
    }

    private static void validateUtf8(byte[] bytes) {
        ByteBuffer buffer = ByteBuffer.wrap(stripBom(bytes));
        try {
            StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(buffer);
        } catch (CharacterCodingException e) {
            throw new ClientRequestException("文件必须是合法 UTF-8 文本");
        }
    }

    private static byte[] stripBom(byte[] bytes) {
        if (bytes.length >= 3 && bytes[0] == UTF8_BOM[0] && bytes[1] == UTF8_BOM[1]
                && bytes[2] == UTF8_BOM[2]) {
            byte[] stripped = new byte[bytes.length - 3];
            System.arraycopy(bytes, 3, stripped, 0, stripped.length);
            return stripped;
        }
        return bytes;
    }

    static String sha256Hex(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }
}
