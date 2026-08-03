package com.spire.copilot.knowledge.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.spire.copilot.config.StorageProperties;
import com.spire.copilot.knowledge.dao.entity.KnowledgeBaseDO;
import com.spire.copilot.knowledge.dao.entity.KnowledgeDocumentDO;
import com.spire.copilot.knowledge.dao.mapper.IngestionTaskMapper;
import com.spire.copilot.knowledge.dao.mapper.KnowledgeBaseMapper;
import com.spire.copilot.knowledge.dao.mapper.KnowledgeDocumentMapper;
import com.spire.copilot.knowledge.service.KnowledgeDocumentService;
import com.spire.copilot.knowledge.storage.LocalFileStorage;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.util.Comparator;
import java.util.UUID;
import javax.sql.DataSource;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest(properties = "copilot.storage.upload-dir=target/test-uploads")
@AutoConfigureMockMvc
@ActiveProfiles("local")
class KnowledgeDocumentUploadTest {

    private static final Path UPLOAD_DIR = Path.of("target/test-uploads").toAbsolutePath();
    private static final ObjectMapper MAPPER = new ObjectMapper();

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private KnowledgeBaseMapper knowledgeBaseMapper;
    @Autowired
    private KnowledgeDocumentMapper knowledgeDocumentMapper;
    @Autowired
    private IngestionTaskMapper ingestionTaskMapper;
    @Autowired
    @Qualifier("businessDataSource")
    private DataSource businessDataSource;

    private String kbId;

    @BeforeEach
    void checkDatabase() throws Exception {
        try (Connection connection = businessDataSource.getConnection()) {
            assumeTrue(connection.isValid(3), "MySQL not reachable");
        }
        kbId = "kb_" + UUID.randomUUID().toString().replace("-", "").substring(0, 16);
        KnowledgeBaseDO kb = new KnowledgeBaseDO();
        kb.setId(kbId);
        kb.setName("上传测试库");
        kb.setEnabled(true);
        knowledgeBaseMapper.insert(kb);
    }

    @AfterAll
    static void cleanUploadDir() throws Exception {
        if (Files.exists(UPLOAD_DIR)) {
            try (var paths = Files.walk(UPLOAD_DIR)) {
                paths.sorted(Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
            }
        }
    }

    private void cleanupDocument(String docId) {
        if (docId != null) {
            KnowledgeDocumentDO doc = knowledgeDocumentMapper.selectById(docId);
            if (doc != null) {
                UPLOAD_DIR.resolve(doc.getStoragePath()).toFile().delete();
                ingestionTaskMapper.delete(new com.baomidou.mybatisplus.core.conditions.query
                        .QueryWrapper<com.spire.copilot.knowledge.dao.entity.IngestionTaskDO>()
                        .eq("document_id", docId));
                knowledgeDocumentMapper.deleteById(docId);
            }
        }
        knowledgeBaseMapper.deleteById(kbId);
    }

    private MockMultipartFile mdFile(String name, String content) {
        return new MockMultipartFile("file", name, "text/markdown",
                content.getBytes(StandardCharsets.UTF_8));
    }

    private JsonNode upload(String filename, String content) throws Exception {
        String body = mockMvc.perform(multipart("/api/knowledge-bases/{kb}/documents/upload", kbId)
                        .file(mdFile(filename, content))
                        .param("gameVersion", "1.0")
                        .param("character", "IRONCLAD")
                        .param("language", "zh-CN"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        return MAPPER.readTree(body);
    }

    @Test
    void uploadReturnsContractFieldsAndPersistsFile() throws Exception {
        JsonNode result = upload("卡牌.md", "# 打击\n基础攻击牌。");
        String docId = result.get("documentId").asText();
        String taskId = result.get("taskId").asText();
        try {
            assertThat(result.get("status").asText()).isEqualTo("UPLOADED");
            assertThat(result.get("duplicate").asBoolean()).isFalse();
            assertThat(taskId).startsWith("ingest_");

            KnowledgeDocumentDO doc = knowledgeDocumentMapper.selectById(docId);
            assertThat(doc.getStoragePath()).matches("[0-9a-f]{32}\\.md");
            assertThat(Files.readString(UPLOAD_DIR.resolve(doc.getStoragePath()))).contains("打击");

            // status query endpoints
            mockMvc.perform(get("/api/knowledge/documents/{id}", docId))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("UPLOADED"));
            mockMvc.perform(get("/api/knowledge/ingestion-tasks/{id}", taskId))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.stage").value("UPLOADED"))
                    .andExpect(jsonPath("$.status").value("PENDING"));
            mockMvc.perform(get("/api/knowledge/documents/{id}", "doc_missing"))
                    .andExpect(status().isNotFound());
        } finally {
            cleanupDocument(docId);
        }
    }

    @Test
    void rejectsDisallowedExtension() throws Exception {
        try {
            mockMvc.perform(multipart("/api/knowledge-bases/{kb}/documents/upload", kbId)
                            .file(new MockMultipartFile("file", "doc.pdf", "application/pdf",
                                    new byte[]{1, 2, 3}))
                            .param("gameVersion", "1.0")
                            .param("character", "IRONCLAD")
                            .param("language", "zh-CN"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.message").value("仅支持 md/markdown/json/txt"));
        } finally {
            cleanupDocument(null);
        }
    }

    @Test
    void rejectsInvalidUtf8() throws Exception {
        try {
            mockMvc.perform(multipart("/api/knowledge-bases/{kb}/documents/upload", kbId)
                            .file(new MockMultipartFile("file", "bad.txt", "text/plain",
                                    new byte[]{0x68, (byte) 0xFF, (byte) 0xFE}))
                            .param("gameVersion", "1.0")
                            .param("character", "IRONCLAD")
                            .param("language", "zh-CN"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.message").value("文件必须是合法 UTF-8 文本"));
        } finally {
            cleanupDocument(null);
        }
    }

    @Test
    void duplicateContentReturnsExistingDocumentIdempotently() throws Exception {
        String content = "# 重复内容测试";
        JsonNode first = upload("a.md", content);
        String docId = first.get("documentId").asText();
        try {
            JsonNode second = upload("b.md", content);
            assertThat(second.get("duplicate").asBoolean()).isTrue();
            assertThat(second.get("documentId").asText()).isEqualTo(docId);
        } finally {
            cleanupDocument(docId);
        }
    }

    @Test
    void rejectsPathTraversalFilename() throws Exception {
        try {
            mockMvc.perform(multipart("/api/knowledge-bases/{kb}/documents/upload", kbId)
                            .file(mdFile("../../evil.md", "evil"))
                            .param("gameVersion", "1.0")
                            .param("character", "IRONCLAD")
                            .param("language", "zh-CN"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.message").value("非法文件名"));
        } finally {
            cleanupDocument(null);
        }
    }

    @Test
    void serviceEnforcesConfiguredSizeLimit() throws Exception {
        StorageProperties tiny = new StorageProperties();
        tiny.setUploadDir("target/test-uploads");
        tiny.setMaxFileBytes(10);
        KnowledgeDocumentService limited = new KnowledgeDocumentService(
                knowledgeBaseMapper, knowledgeDocumentMapper, ingestionTaskMapper,
                new LocalFileStorage(tiny), tiny);
        try {
            assertThat(org.assertj.core.api.Assertions.catchThrowable(() -> limited.upload(kbId,
                    mdFile("big.md", "0123456789ABCDEF"),
                    new KnowledgeDocumentService.UploadMeta("1.0", "IRONCLAD", "zh-CN",
                            null, null, null, false))))
                    .hasMessage("文件超过大小限制");
        } finally {
            cleanupDocument(null);
        }
    }
}
