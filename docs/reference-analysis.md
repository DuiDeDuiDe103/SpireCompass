# Reagent 参考分析（阶段 0 交付物）

> 本文基于对参考仓库真实源码的阅读整理，用于指导 SpireCompass（spire-copilot）最小实现。
> 标注【实际】= 源码实际行为；【推断】= 合理推断；【NEW_DESIGN】= 参考仓库无对应实现，为新项目新增设计。

## 0. 基线与 Git 状态记录

| 项 | 值 |
|---|---|
| REFERENCE_REPO | `D:\JAVA\Reagent` |
| 文档原定 REFERENCE_COMMIT | `1b684b96533b0fade2a410d25466679f4ae38e54`（远端 `refs/pull/102/head`，本地不存在） |
| **实际采用基线** | `0f7c8ac58ff82de52945c2d3d5eaa47e64dd7d2b`（origin/main，用户于 2026-08-03 确认，方案 2） |
| 基线差异 | `0f7c8ac` 比 PR#102 新，含 `1bdfe66` 分块策略重构（删除旧策略模式与 VectorChunk）等提交 |
| 参考仓库工作树 | 存在用户自有的未跟踪文件（docs/、frontend/、deploy/ 等）与一处 .idea 修改；用户已确认以当前 main 继续。本项目承诺不修改参考仓库任何文件 |
| 目标仓库 | `D:\JAVA\SpireCompass`，分支 `codex/spire-copilot-mvp`（自 main `ac172da` 创建） |

## 1. 参考仓库核心调用链【实际】

### 1.1 聊天主链（GET `/rag/v3/chat`，SseEmitter）

```
RAGChatController.chat
→ RAGChatServiceImpl.streamChat（雪花 conversationId/taskId；构造 StreamChatEventHandler 即发 meta）
→ ChatQueueLimiter.enqueue（Redis 分布式限流，拒绝走 reject 事件序列）
→ StreamChatTraceRunner.run（trace 包装 callback）
→ StreamChatPipeline.execute：
   loadMemory        并行加载历史(8轮×2条)+摘要，追加 user 消息落库
→ rewriteQuery       LLM 改写+拆分子问题
→ resolveIntents     子问题并行意图分类，score≥0.35，总量封顶 3
→ handleGuidance     多知识库歧义澄清（可短路结束）
→ handleSystemOnly   纯系统意图走自定义模板（可短路）
→ retrieve           RetrievalEngine：KB 多通道检索+rerank 与 MCP 工具并行
→ handleEmptyRetrieval 全空则回复"未检索到"（短路）
→ streamRagResponse  来源编号装配→引用角标替换→Prompt 组装→LLM 流式→SSE
```

停止：POST `/rag/v3/stop?taskId` → StreamTaskManager：Redis bucket+topic 广播，本地 Guava Cache 查任务 → CAS cancelled → handle.cancel()（取消 LLM 流）→ 已生成内容以 INTERRUPTED 落库 → 发 cancel+done。写侧每次回调都查取消标志。

**已知缺陷【实际】**：客户端断连不会反向取消 LLM 流，只是发送变为 no-op。新项目必须自己实现断连取消并测试。

### 1.2 检索链【实际】

`MultiChannelRetrievalEngine`：通道并行（vector 恒开；keyword=ES/graph=LightRAG/web=You.com 条件装配，默认全关）→ 后置处理器链：Dedup(按 chunkId/SHA-256) → RRF 融合(单通道跳过) → Rerank(qwen3-rerank，可 noop) → MetadataEnrichment。预算三段：recall-budget 20 / rerank-candidate-limit 40 / default-top-k 10，启动校验不变式。

pgvector 访问【实际】：纯 JdbcTemplate 手写 SQL：

```sql
SELECT id, content, 1 - (embedding <=> ?::vector) AS score
FROM t_knowledge_vector
WHERE collection_name IN (...)
ORDER BY embedding <=> ?::vector LIMIT ?
```

表 `t_knowledge_vector(id VARCHAR(20) PK, collection_name, content TEXT, metadata JSONB, embedding vector(1536))`；索引 HNSW `vector_cosine_ops`；查询向量先 L2 归一化；`metadataFilters` 接口存在但 PG 实现未用（只按 collection_name 过滤）；按 `metadata->>'doc_id'` 删文档向量。维度 1536 三处硬约束（配置、DDL、embedding 请求参数）。

### 1.3 入库链【实际】

上传端点 `POST /api/ragent/knowledge-base/{kb-id}/docs/upload`（multipart）：知识库存在校验 → ingestionSpec 预校验 → FileStorageService 存 S3/OSS → MIME(Tika) 可解析校验 → `t_knowledge_document` status=pending。**上传无内容级去重**；上传与分块是两个端点。

分块触发：RocketMQ 事务消息 → 消费者 executeChunk：CAS pending→running → 读对象存储字节 → **DefaultIngestionKernel 五步**（identity→parse→chunk→embed→index）→ success/failed，无自动重试，30 分钟卡死 RUNNING 由定时任务重置。

内核细节：
- parse：ParserRegistry 按 MIME 路由（pdf/office/md/html/…），产出 Block 列表（commonmark AST）。
- chunk：ChunkBudget(maxChars=1024, overlap=128, rows=50, tolerance=3)；按标题章节打包，节内切分用 TextSplitter（边界回溯：换行→中文句末→英文句末）；embeddingText = 章节路径前缀 + 正文。
- embed：embedBatch 逐条校验维度 == target.dimension。
- index：ChunkIndexWriter 单事务扇出 ChunkSink：RelationalChunkSink（t_knowledge_chunk，先删后插）+ VectorChunkSink（t_knowledge_vector，先按 doc_id 删后插，幂等）。

### 1.4 MCP【实际】

客户端：McpClientAutoConfiguration 启动连 `rag.mcp.servers[*].url`+/mcp，Streamable HTTP 传输，listTools 注册进 DefaultMcpToolRegistry；调用时 LLMMcpParameterExtractor 提参（三态 SUCCESS/NEED_CLARIFICATION/FAILED）→ McpSyncClient.callTool。

服务端（mcp-server 独立进程）：Streamable HTTP servlet 挂 `/mcp`，4 个工具 weather_query/sales_query/ticket_query/youcom_search，均 mock/外部 API。**无任何杀戮尖塔工具**。

### 1.5 基础设施【实际】

- LLM：`LLMService.streamChat(ChatRequest, StreamCallback) → StreamCancellationHandle`；ChatClient 为 OpenAI 风格（OkHttp + SSE 行解析），多 provider 路由+熔断。StreamCallback：onContent/onThinking/onSources/onGroundingChunks/onComplete/onError。
- Embedding：`EmbeddingService.embedBatch(texts, model)`，OpenAI 风格 `/v1/embeddings`，请求带 dimensions 参数；默认 qwen3-embedding，1536 维。
- 数据源：**单一 PostgreSQL 16 + pgvector**，MyBatis-Plus 与 JdbcTemplate 共用；**全仓无 MySQL**。
- 状态文件契约（脚本层，非 Java）【实际】：CommunicationMod 外部进程协议，状态追加写 `communicationmod-states.ndjson`，核心字段 `in_game, ready_for_command, game_state{class, ascension_level, act, floor, current_hp, max_hp, gold, deck, relics, potions, map, screen_type, screen_state, combat_state, room_type}`。

## 2. 新项目最小调用链

### 2.1 问答链路

```
GET /api/chat/stream?question&conversationId
→ ChatController 创建 SseEmitter，发 meta{conversationId, taskId}
→ ChatPipeline（单线程池执行）：
   loadMemory        MySQL 最近 N 轮（N=8×2 条，user/assistant）
→ resolveMode        规则匹配 KNOWLEDGE_QA | CURRENT_DECISION（无 LLM）
→ [CURRENT_DECISION] SpireStateClient 调 MCP get_current_spire_decision
                     不可用/过期 → ERROR 事件降级，不调 LLM
→ buildRetrievalQuery  实体别名归一化（规则表）+ 决策紧凑查询
→ retrieve           pgvector 单通道余弦 TopK（recall 20）+ 元数据过滤（character/gameVersion/entityType）
→ rerank（可配置，默认关/noop）
→ buildPrompt        系统提示词（双策略契约）+ 记忆 + 证据（带来源编号）+ 问题
→ llm.streamChat     OpenAI 兼容流式，callback 检查取消标志
→ SSE message* → finish{sources} → done；异常发 ERROR 后仍发 done
→ MySQL 保存 user/assistant 消息 + 最小 trace
POST /api/chat/stop?taskId 取消：取消 LLM 流句柄，写侧抑制，发 done
```

### 2.2 入库链路

```
POST /api/knowledge-bases/{kbId}/documents/upload（multipart）
→ 校验 kb 存在启用 / 扩展名(.md/.markdown/.json/.txt) / UTF-8 / 大小≤10MB
→ SHA-256 同库去重 → 服务端 ID 文件名落本地受控目录
→ MySQL knowledge_document + ingestion_task（UPLOADED）
→ autoIndex=true 时本地线程池同步执行入库状态机：
   UPLOADED→PARSING→CHUNKING→EMBEDDING→INDEXING→INDEXED（失败→FAILED 记阶段+摘要）
→ 解析(md: commonmark 段落/标题；json: 事实条目展平；txt: 段落) → 分块(预算 1024/128) → embedBatch 校验维度
→ 幂等写 pgvector：DELETE WHERE document_id=? → 批量 INSERT → 成功后 MySQL 置 INDEXED
```

## 3. 参考类 → 新项目类映射表

| 参考能力 | 参考入口 | 新项目处理 | 新入口 | 理由 |
|---|---|---|---|---|
| SSE 聊天端点 | RAGChatController | 保留契约，简化参数（去 deepThinking/幂等注解） | ChatController | 前端需要 SSE |
| 管线编排 | StreamChatPipeline(8 阶段) | 简化为 6 阶段 | ChatPipeline | 无意图树/歧义引导 |
| SSE 事件与写侧 | StreamChatEventHandler + SseEmitterSender | 保留思想（closed CAS、取消检查、攒批），删除 think/sources 暂存复杂度 | SseWriter + ChatStreamCallback | 契约一致、实现更小 |
| 任务取消 | StreamTaskManager(Redis 广播) | 简化为进程内 ConcurrentHashMap + AtomicBoolean | StreamTaskManager | 单机单进程，无需 Redis |
| 对话记忆 | DefaultConversationMemoryService + JdbcConversationMemoryStore | 只保留最近 N 轮历史，删除摘要 | ConversationMemoryService | 个人 MVP 足够 |
| 查询改写 | QueryRewriteService(LLM) | 删除 LLM 改写，保留原问题；别名归一化用规则表 | EntityAliasNormalizer | 省一次 LLM 调用，实体名归一用确定性规则 |
| 意图树 | IntentResolver/IntentClassifier/IntentGuidanceService | 删除，替换为两类模式规则 | RequestModeResolver | 只有攻略问答与局面分析 |
| 多通道检索 | MultiChannelRetrievalEngine + 4 通道 | 简化为单一向量通道 + 可选 rerank | VectorRetrievalService | ES/图谱/联网均禁止引入 |
| 后置处理链 | Dedup/RRF/Rerank/Enrichment | 只保留 rerank 可选挂点 | RerankService(noop 默认) | 单通道无需去重/融合 |
| pgvector 访问 | PgVectorStoreService/RetrieverService/Admin | 保留思想（JdbcTemplate + <=> 余弦 + 字面量传参），扩列 | PgVectorRepository | 契约验证过；新增过滤列 |
| 入库内核 | DefaultIngestionKernel(5 步) | 保留状态机思想，MQ→本地线程池；解析器只留 md/json/txt | IngestionService + FactParser | 硬性非目标禁 MQ |
| 分块 | ChunkingService/ChunkBudget/TextSplitter | 保留预算+边界回溯切分思想，删除 Block 类型分发体系 | FactChunker | 事实文档结构简单 |
| 文件存储 | DefaultFileStorageService(S3/OSS) | 替换为受控本地目录 | LocalFileStorage | 非目标禁对象存储 |
| LLM 客户端 | LLMService/ChatClient/RoutingLLMService | 保留 StreamCallback/StreamCancellationHandle 接口思想，只留一个 OpenAI 兼容实现 + Mock 实现 | LlmClient 接口 | 测试必须可 Mock |
| Embedding | EmbeddingService/RoutingEmbeddingService | 单实现 OpenAI 风格 /v1/embeddings + Mock | EmbeddingClient 接口 | 维度校验保留 |
| MCP 客户端 | McpClientAutoConfiguration/DefaultMcpToolRegistry | 保留 Streamable HTTP 调用方式，只注册一个工具一个 server | SpireStateMcpClient | 单一工具无需注册表抽象 |
| MCP 服务端 | mcp-server(4 个 mock 工具) | 参考装配方式（Streamable HTTP /mcp），工具全部新写 | spire-state-mcp 模块 | 【NEW_DESIGN】参考无杀戮尖塔工具 |
| 来源编号 | SourcesAssembler/CitationContextEnricher | 简化：finish 事件带 sources，证据块标注 [N] | SourceAssembler | 引用契约保留 |
| 限流/幂等/鉴权 | ChatQueueLimiter/sa-token/@IdempotentSubmit | 删除 | 无 | 单用户单机 |
| trace | StreamChatTraceRunner + t_rag_trace_run/node | 最小化：chat_message 记录耗时/检索数 | — | 不建独立 trace 表体系 |

## 4. 每个能力的处理结论

| 能力 | 结论 | 说明 |
|---|---|---|
| SSE 流式聊天 | 复用思想 | meta/message/finish/done 契约保留；新增 error 事件（参考用 reject/cancel，统一简化） |
| 客户端断连取消 | 简化+补强 | 参考未实现断连取消【实际】；新项目注册 emitter.onCompletion/onError 触发 cancel，并测试 |
| 对话记忆 | 简化实现 | 仅最近 N 轮，MySQL chat_message，无摘要无 Redis 锁 |
| LLM 查询改写/拆分 | 明确删除 | 单次提问场景，改写收益低、成本高 |
| 意图树/歧义引导 | 明确删除 | 换规则模式解析（§九） |
| 多通道混合检索 | 明确删除 | 无 ES/图谱/联网依赖；单向量通道，除非测试证明收益 |
| Rerank | 简化实现 | 配置开关，默认 noop，接口保留 |
| 消息摘要/标题生成 | 明确删除 | 会话标题用首问截断代替 |
| MQ 异步入库 | 明确删除 | 本地线程池同步状态机 |
| 对象存储 | 明确删除 | 受控本地目录 + 服务端 ID 文件名 |
| PDF/Office/HTML 解析 | 明确删除 | 只留 md/json/txt；Tika 也可删（扩展名+UTF-8 校验足够） |
| 分布式限流/鉴权/审计 | 明确删除 | 单用户 |
| MySQL 业务库 | NEW_DESIGN | 参考无 MySQL（单 PG）；按任务文档 §7.2 新建 5 张表，双数据源显式配置 |
| 杀戮尖塔状态 MCP 工具 | NEW_DESIGN | 参考无实现；按任务文档 §十契约新写，状态来源为 GAME_STATE_FILE（latest-state.json，原子替换或 JSON 校验+有限重试） |
| 别名归一化 | NEW_DESIGN | 参考的 t_query_term_mapping 思想（关键词归一化表），简化为配置文件/表驱动规则 |

## 5. 行为契约

### 5.1 SSE 契约（新项目）

事件名小写（与参考一致）：`meta` → `message`* → `finish` → `done`；异常路径 `error` 后仍必须 `done`。

| 事件 | 负载 | 说明 |
|---|---|---|
| meta | `{conversationId, taskId}` | 第一发 |
| message | `{delta}` | 增量文本，攒批≥1 字符即发（配置 chunkSize，默认 8） |
| finish | `{messageId, sources[{index,docId,title,excerpt}], status: NORMAL|INTERRUPTED}` | 来源随 finish 下发（参考同思路） |
| error | `{code, message}` | 可恢复的用户可见错误（MCP 不可用、检索失败、模型失败） |
| done | `"[DONE]"` | 流关闭前最后一发，任何路径必达 |

不变式：① 正常/异常/取消路径最终都发 done；② 取消后写侧每步查标志，不再发事件；③ 断连后发送 no-op 且触发取消；④ 同 conversation 后到的旧 taskId 结果丢弃（按 stateFingerprint/taskId 版本比较）；⑤ 日志不出现 API Key。

### 5.2 检索契约

- 单通道：query embedding（L2 归一）→ `1 - (embedding <=> ?::vector)` 余弦相似，`WHERE knowledge_base_id=? AND enabled=true` + character/gameVersion/entityType 等值过滤，`ORDER BY embedding <=> ? LIMIT recall`；recall=20 → rerank(可选) → topK=8。
- HNSW 索引 + `vector_cosine_ops`；数据量小（个人），HNSW 理由：pgvector 原生、构建/查询均衡；若 <2000 行可先不建索引（顺序扫描也毫秒级），启动时按配置决定——选择仍保留 HNSW 以对齐契约。
- 维度从配置读取，启动时与 PG 列维度校验（查 information_schema/atttypmod），不一致快速失败——改进参考的 DDL 硬编码。
- CURRENT_DECISION 查询构造：`{screenType} {character} act{act} 候选:{choices 归一化名} 遗物:{核心遗物}`，牌组只给摘要（攻击/防御/能力数量+关键牌），不逐张展开。

### 5.3 MCP 契约

- 传输：Streamable HTTP（MCP SDK），spire-state-mcp 独立进程，`/mcp` 端点；copilot-app 启动时 initialize + listTools。
- 工具 `get_current_spire_decision`，无参；返回任务文档 §十的压缩决策 JSON。
- 只读：进程内不持有任何向游戏写命令的代码路径；文件仅 `Files.readString`。
- 半写入防护：读取后做 JSON 解析校验，失败有限重试（3 次 × 100ms）；仍失败按 INVALID_STATE 返回 available=false。
- 过期：`capturedAt` 早于 now - staleness-seconds（默认 120s）→ `STALE_STATE`。
- 非决策界面（战斗中/无 screen）→ available=false + reason。

### 5.4 入库契约

状态机 `UPLOADED→PARSING→CHUNKING→EMBEDDING→INDEXING→INDEXED | FAILED(stage+errorSummary)`；ingestion_task 记录每阶段时间戳与重试次数。幂等重建：先 `DELETE FROM knowledge_chunk_vector WHERE document_id=?` 再批量插入，全成功后才更新 MySQL 为 INDEXED（不做跨库分布式事务，失败可整体重放）。删除文档：删本地文件 + MySQL 记录 + pgvector 分块，任一步失败返回部分失败状态允许重试。

## 6. 依赖选择与裁剪

保留：spring-boot-dependencies 3.5.7 BOM、starter-web、starter-jdbc、mybatis-plus-spring-boot3-starter（方言改 MYSQL）、mysql-connector-j（新增，参考没有）、org.postgresql:postgresql、com.pgvector:pgvector、commonmark(+gfm-tables)、okhttp、gson（或统一 Jackson——选 Jackson，减少一个依赖）、modelcontextprotocol.sdk:mcp(+mcp-json-jackson2)、lombok、starter-test/mockito。

删除：redis/redisson、sa-token、rocketmq、transmittable-thread-local、milvus-sdk、elasticsearch-java、aws-s3/aliyun-oss、tika（只需 md/json/txt）、batik、bizlog-sdk、hutool（SHA-256 用 JDK MessageDigest、ID 用自写/UUID）、guava（JDK 替代）、javax.validation（旧 API）。

结论：相对参考删除全部中间件型依赖，只保留 web/jdbc/mybatis-plus/双数据库驱动/commonmark/okhttp/mcp-sdk。

## 7. 主要风险与验证方式

| 风险 | 影响 | 验证方式 |
|---|---|---|
| 双数据源路由错误（MyBatis-Plus 误连 PG 或 JdbcTemplate 误连 MySQL） | 数据写错库 | 双数据源路由测试：各自执行 `SELECT VERSION()` 断言数据库类型 |
| SSE 断连/取消未真正停止 LLM 流 | 资源泄漏、旧结果覆盖 | 停止任务测试 + 断连模拟测试 + 旧结果抛弃测试 |
| pgvector 维度与模型不一致 | 入库即失败 | 启动校验 + 入库前维度断言测试 |
| 状态文件半写入读到脏 JSON | MCP 返回错误状态 | 截断 JSON fixture 测试（§十四清单） |
| 幂等重建半途失败 | MySQL 与向量不一致 | 重索引幂等测试 + 失败注入（Mock embedding 抛错）后重试 |
| 跨库"假事务" | MySQL 显示 INDEXED 但无向量 | 顺序约束：向量成功后才改 MySQL；测试断言顺序 |
| LLM/Embedding 测试依赖付费 API | CI 不可运行 | Mock LlmClient/EmbeddingClient（确定性向量）覆盖全部单测 |
| 参考的 metadataFilters 未落地问题 | 过滤失效 | 过滤条件下推到 SQL 并写版本过滤/别名召回测试 |

## 8. 阶段 0 结论

参考仓库核心契约已摸清；新项目按 §2 两条最小链路、§3 映射表推进。MySQL 业务库与杀戮尖塔 MCP 工具均为 NEW_DESIGN，无参考实现可抄，按任务文档 §7.2/§十契约设计。阶段 0 门禁满足，进入阶段 1。
