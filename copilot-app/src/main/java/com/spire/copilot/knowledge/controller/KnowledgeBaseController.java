package com.spire.copilot.knowledge.controller;

import com.spire.copilot.knowledge.dao.entity.KnowledgeBaseDO;
import com.spire.copilot.knowledge.dao.mapper.KnowledgeBaseMapper;
import com.spire.copilot.web.ClientRequestException;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/knowledge-bases")
public class KnowledgeBaseController {

    private final KnowledgeBaseMapper knowledgeBaseMapper;

    public KnowledgeBaseController(KnowledgeBaseMapper knowledgeBaseMapper) {
        this.knowledgeBaseMapper = knowledgeBaseMapper;
    }

    @PostMapping
    public KnowledgeBaseDO create(@RequestBody Map<String, String> body) {
        String name = body.get("name");
        if (!StringUtils.hasText(name)) {
            throw new ClientRequestException("name 不能为空");
        }
        KnowledgeBaseDO kb = new KnowledgeBaseDO();
        kb.setId("kb_" + UUID.randomUUID().toString().replace("-", "").substring(0, 20));
        kb.setName(name);
        kb.setDescription(body.get("description"));
        kb.setEnabled(true);
        knowledgeBaseMapper.insert(kb);
        return kb;
    }

    @GetMapping
    public List<KnowledgeBaseDO> list() {
        return knowledgeBaseMapper.selectList(null);
    }
}
