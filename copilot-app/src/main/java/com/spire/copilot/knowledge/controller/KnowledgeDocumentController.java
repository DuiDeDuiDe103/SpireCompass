package com.spire.copilot.knowledge.controller;

import com.spire.copilot.knowledge.service.KnowledgeDocumentService;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/knowledge-bases/{knowledgeBaseId}/documents")
public class KnowledgeDocumentController {

    private final KnowledgeDocumentService knowledgeDocumentService;

    public KnowledgeDocumentController(KnowledgeDocumentService knowledgeDocumentService) {
        this.knowledgeDocumentService = knowledgeDocumentService;
    }

    @PostMapping(path = "/upload", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public KnowledgeDocumentService.UploadResult upload(
            @PathVariable("knowledgeBaseId") String knowledgeBaseId,
            @RequestPart("file") MultipartFile file,
            @RequestParam("gameVersion") String gameVersion,
            @RequestParam("character") String character,
            @RequestParam("language") String language,
            @RequestParam(value = "sourceType", required = false) String sourceType,
            @RequestParam(value = "sourceUrl", required = false) String sourceUrl,
            @RequestParam(value = "sourceLicense", required = false) String sourceLicense,
            @RequestParam(value = "autoIndex", defaultValue = "true") boolean autoIndex) {
        KnowledgeDocumentService.UploadMeta meta = new KnowledgeDocumentService.UploadMeta(
                gameVersion, character, language, sourceType, sourceUrl, sourceLicense, autoIndex);
        return knowledgeDocumentService.upload(knowledgeBaseId, file, meta);
    }
}
