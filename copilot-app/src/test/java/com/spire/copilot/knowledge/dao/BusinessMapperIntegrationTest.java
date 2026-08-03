package com.spire.copilot.knowledge.dao;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.spire.copilot.knowledge.dao.entity.ChatMessageDO;
import com.spire.copilot.knowledge.dao.entity.ConversationDO;
import com.spire.copilot.knowledge.dao.entity.IngestionTaskDO;
import com.spire.copilot.knowledge.dao.entity.KnowledgeBaseDO;
import com.spire.copilot.knowledge.dao.entity.KnowledgeDocumentDO;
import com.spire.copilot.knowledge.dao.mapper.ChatMessageMapper;
import com.spire.copilot.knowledge.dao.mapper.ConversationMapper;
import com.spire.copilot.knowledge.dao.mapper.IngestionTaskMapper;
import com.spire.copilot.knowledge.dao.mapper.KnowledgeBaseMapper;
import com.spire.copilot.knowledge.dao.mapper.KnowledgeDocumentMapper;
import java.sql.Connection;
import java.time.LocalDateTime;
import java.util.UUID;
import javax.sql.DataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

/** Real-MySQL round-trip proving MyBatis-Plus binds to the business datasource. */
@SpringBootTest
@ActiveProfiles("local")
class BusinessMapperIntegrationTest {

    @Autowired
    @Qualifier("businessDataSource")
    private DataSource businessDataSource;

    @Autowired
    private KnowledgeBaseMapper knowledgeBaseMapper;
    @Autowired
    private KnowledgeDocumentMapper knowledgeDocumentMapper;
    @Autowired
    private IngestionTaskMapper ingestionTaskMapper;
    @Autowired
    private ConversationMapper conversationMapper;
    @Autowired
    private ChatMessageMapper chatMessageMapper;

    private String kbId;
    private String docId;
    private String taskId;
    private String conversationId;
    private String messageId;

    @BeforeEach
    void checkDatabase() throws Exception {
        try (Connection connection = businessDataSource.getConnection()) {
            assumeTrue(connection.isValid(3), "MySQL not reachable");
        }
    }

    @AfterEach
    void cleanup() {
        if (messageId != null) {
            chatMessageMapper.deleteById(messageId);
        }
        if (conversationId != null) {
            conversationMapper.deleteById(conversationId);
        }
        if (taskId != null) {
            ingestionTaskMapper.deleteById(taskId);
        }
        if (docId != null) {
            knowledgeDocumentMapper.deleteById(docId);
        }
        if (kbId != null) {
            knowledgeBaseMapper.deleteById(kbId);
        }
    }

    @Test
    void documentRoundTripIncludingReservedWordColumns() {
        kbId = "kb_" + UUID.randomUUID().toString().replace("-", "").substring(0, 16);
        KnowledgeBaseDO kb = new KnowledgeBaseDO();
        kb.setId(kbId);
        kb.setName("铁甲战士事实库");
        kb.setEnabled(true);
        assertThat(knowledgeBaseMapper.insert(kb)).isEqualTo(1);

        docId = "doc_" + UUID.randomUUID().toString().replace("-", "").substring(0, 16);
        KnowledgeDocumentDO doc = new KnowledgeDocumentDO();
        doc.setId(docId);
        doc.setKnowledgeBaseId(kbId);
        doc.setOriginalFilename("卡牌.md");
        doc.setStoragePath("uploads/" + docId + ".md");
        doc.setSha256("a".repeat(64));
        doc.setFormat("md");
        doc.setFileSize(1234L);
        doc.setGameVersion("1.0");
        doc.setCharacter("IRONCLAD");
        doc.setLanguage("zh-CN");
        doc.setSourceType("MANUAL_VERIFIED");
        doc.setStatus("UPLOADED");
        doc.setChunkCount(0);
        assertThat(knowledgeDocumentMapper.insert(doc)).isEqualTo(1);

        KnowledgeDocumentDO loaded = knowledgeDocumentMapper.selectById(docId);
        assertThat(loaded).isNotNull();
        assertThat(loaded.getCharacter()).isEqualTo("IRONCLAD");
        assertThat(loaded.getLanguage()).isEqualTo("zh-CN");
        assertThat(loaded.getOriginalFilename()).isEqualTo("卡牌.md");
        assertThat(knowledgeBaseMapper.selectById(kbId).getName()).isEqualTo("铁甲战士事实库");
    }

    @Test
    void ingestionTaskAndChatHistoryRoundTrip() {
        kbId = "kb_" + UUID.randomUUID().toString().replace("-", "").substring(0, 16);
        KnowledgeBaseDO kb = new KnowledgeBaseDO();
        kb.setId(kbId);
        kb.setName("临时库");
        kb.setEnabled(true);
        knowledgeBaseMapper.insert(kb);

        docId = "doc_" + UUID.randomUUID().toString().replace("-", "").substring(0, 16);
        KnowledgeDocumentDO doc = new KnowledgeDocumentDO();
        doc.setId(docId);
        doc.setKnowledgeBaseId(kbId);
        doc.setOriginalFilename("x.txt");
        doc.setStoragePath("uploads/" + docId + ".txt");
        doc.setSha256("b".repeat(64));
        doc.setFormat("txt");
        doc.setFileSize(10L);
        doc.setGameVersion("1.0");
        doc.setCharacter("GLOBAL");
        doc.setLanguage("zh-CN");
        doc.setSourceType("MANUAL_VERIFIED");
        doc.setStatus("UPLOADED");
        doc.setChunkCount(0);
        knowledgeDocumentMapper.insert(doc);

        taskId = "ingest_" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        IngestionTaskDO task = new IngestionTaskDO();
        task.setId(taskId);
        task.setDocumentId(docId);
        task.setStage("UPLOADED");
        task.setStatus("RUNNING");
        task.setRetryCount(0);
        task.setStartedAt(LocalDateTime.now());
        assertThat(ingestionTaskMapper.insert(task)).isEqualTo(1);
        assertThat(ingestionTaskMapper.selectList(
                new QueryWrapper<IngestionTaskDO>().eq("document_id", docId))).hasSize(1);

        conversationId = "conv_" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        ConversationDO conversation = new ConversationDO();
        conversation.setId(conversationId);
        conversation.setTitle("测试会话");
        assertThat(conversationMapper.insert(conversation)).isEqualTo(1);

        messageId = "msg_" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        ChatMessageDO message = new ChatMessageDO();
        message.setId(messageId);
        message.setConversationId(conversationId);
        message.setRole("user");
        message.setContent("分析当前局面");
        message.setTaskId("task-x");
        assertThat(chatMessageMapper.insert(message)).isEqualTo(1);
        assertThat(chatMessageMapper.selectList(
                new QueryWrapper<ChatMessageDO>().eq("conversation_id", conversationId)
                        .orderByAsc("created_at"))).hasSize(1);
    }
}
