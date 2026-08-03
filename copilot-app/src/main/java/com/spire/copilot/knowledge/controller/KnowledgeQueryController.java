package com.spire.copilot.knowledge.controller;

import com.spire.copilot.knowledge.dao.entity.IngestionTaskDO;
import com.spire.copilot.knowledge.dao.entity.KnowledgeDocumentDO;
import com.spire.copilot.knowledge.dao.mapper.IngestionTaskMapper;
import com.spire.copilot.knowledge.dao.mapper.KnowledgeDocumentMapper;
import com.spire.copilot.web.NotFoundException;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/knowledge")
public class KnowledgeQueryController {

    private final KnowledgeDocumentMapper knowledgeDocumentMapper;
    private final IngestionTaskMapper ingestionTaskMapper;

    public KnowledgeQueryController(KnowledgeDocumentMapper knowledgeDocumentMapper,
            IngestionTaskMapper ingestionTaskMapper) {
        this.knowledgeDocumentMapper = knowledgeDocumentMapper;
        this.ingestionTaskMapper = ingestionTaskMapper;
    }

    @GetMapping("/documents/{documentId}")
    public KnowledgeDocumentDO document(@PathVariable("documentId") String documentId) {
        KnowledgeDocumentDO doc = knowledgeDocumentMapper.selectById(documentId);
        if (doc == null) {
            throw new NotFoundException("文档不存在");
        }
        return doc;
    }

    @GetMapping("/ingestion-tasks/{taskId}")
    public IngestionTaskDO ingestionTask(@PathVariable("taskId") String taskId) {
        IngestionTaskDO task = ingestionTaskMapper.selectById(taskId);
        if (task == null) {
            throw new NotFoundException("入库任务不存在");
        }
        return task;
    }
}
