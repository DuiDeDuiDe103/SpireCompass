# Implementation Loop

## Current state
- Current stage: 阶段 2（事实知识库）
- Current branch: codex/spire-copilot-mvp
- Last accepted commit: （以 git HEAD 为准；各阶段提交哈希记录于进度报告）
- Overall status: IN_PROGRESS

## Baseline decision
- 文档原定 REFERENCE_COMMIT `1b684b9` 本地不存在（远端 refs/pull/102/head）；参考仓库 HEAD 为 `0f7c8ac`。
- 用户于 2026-08-03 选择方案 2：以 `0f7c8ac58ff82de52945c2d3d5eaa47e64dd7d2b` 作为实际参考基线。
- 本项目不修改参考仓库任何文件。

## Iteration 1（阶段 0：参考分析）
- Objective: 完成 docs/reference-analysis.md，记录基线与核心契约
- Acceptance criteria: 分析文档覆盖调用链/映射表/契约/依赖裁剪/风险；不写业务代码
- Reference symbols/files: RAGChatController, StreamChatPipeline, RetrievalEngine, PgVector*, DefaultIngestionKernel, KnowledgeDocumentController, infra-ai, mcp-server（详见 reference-analysis.md）
- Verification: 3 个只读研究代理完整阅读源码并交叉确认；参考仓库无任何写操作

## Iteration 2（阶段 1：项目骨架）
- Objective: 父 POM + copilot-app + spire-state-mcp 骨架，可构建可启动
- Verification: `./mvnw -q -DskipTests package` EXIT=0（JDK17）；启动后 `curl /api/health` 返回 {"app":"copilot-app","status":"ok"}
- 备注: Java 17 release 编译（JDK17 位于 D:\JAVA\JDK17）；不使用 Lombok（records 代替），避免 JDK 兼容风险

## Iteration 3（阶段 1：LLM 客户端抽象）
- Objective: LlmClient/StreamCallback/StreamCancellationHandle 抽象 + MockLlmClient
- Verification: `./mvnw -pl copilot-app test -Dtest=MockLlmClientTest` → Tests run: 3, Failures: 0（正常流/取消停流/错误路径）
- 设计: 取消句柄 CAS 单次触发 + 迟到注册立即执行；Mock 支持延迟与故障注入

## Iteration 4（阶段 1：SSE 事件模型与聊天接口）
- Objective: meta→message→finish→done 契约、ERROR 降级、stop 端点、断连取消
- Verification: `./mvnw -pl copilot-app test` → 8 tests, 0 failures（MockLlmClient 3 + ChatStop 2 + ChatStreamMvc 3）；真实启动 curl /api/chat/stream 观测到完整事件序列
- 设计: SseWriter closed-CAS 防关后写；StreamTaskManager 进程内注册表；断连 onTimeout/onError 触发 cancel（修正参考实现缺陷）

## Iteration 5（阶段 1：真实 LLM 客户端）
- Objective: OpenAI 兼容流式客户端（JDK HttpClient + SSE 行解析）
- Verification: `./mvnw -pl copilot-app test` → 11 tests, 0 failures（新增 3 个本地 HttpServer stub 测试：解析/HTTP 错误/中途取消）
- 阶段 1 门禁: 骨架✅ 可替换 LLM✅ SSE 契约✅ 异常与停止测试✅（暂不接知识库/MCP 符合计划）

## Iteration 6（阶段 2：双数据源与 schema）
- Objective: MySQL 业务库 + PostgreSQL/pgvector 双数据源、schema、compose、路由证明
- Verification: `./mvnw -pl copilot-app test` → 15 tests, 0 failures；DataSourceRoutingTest 4 项在真实库上通过（business=MySQL 8.0.43 本地、vector=PostgreSQL 16 容器，vectorJdbcTemplate 确连 PG）
- 环境: 本地 MySQL 8.0（root/123456，凭据仅存 git-ignore 的 application-local.yaml）；pgvector 容器由 docker compose up -d postgres 启动，schema 自动初始化
- 修复: MySQL 保留字 character/language 反引号；MyBatis-Plus 3.5.14 需 mybatis-plus-jsqlparser；MySQL VERSION() 纯数字改用 JDBC 元数据判引擎

## Iteration 7（阶段 2：MySQL 实体与 Mapper）
- Objective: 5 张业务表实体 + Mapper + 真实 MySQL round-trip
- Verification: BusinessMapperIntegrationTest 2 tests 0 failures（含保留字列 character/language 回读、UTF-8 中文、任务/会话/消息链路）
- 设计: IdType.INPUT 服务端 ID；column-format 反引号全局包裹列名

## Iteration 8（阶段 2：Multipart 上传接口）
- Objective: 上传接口 + 文件安全校验（kb 存在、扩展名白名单、UTF-8、大小、SHA-256 去重、路径安全、本地存储、MySQL 记录）
- Verification: `./mvnw -pl copilot-app test` → 23 tests, 0 failures（新增 KnowledgeDocumentUploadTest 6 项：成功/重复幂等/非法格式/超限/路径穿越/知识库不存在）
- 设计: LocalFileStorage 服务端生成 32-hex 文件名 + safeResolve；DB 插入失败回滚文件；triggerIngestion 挂点

## Iteration 9（阶段 2：上传契约对齐）
- Objective: 上传 API 对齐文档 §8.1（响应 documentId/taskId/status/duplicate、上传即建 ingestion_task、文档与任务状态查询端点）
- Verification: `./mvnw -pl copilot-app test` → 23 tests, 0 failures；commit 5a1415c
- 备注: 该提交哈希为删除事故前历史；git 历史因外部删除丢失，已于事故后从会话转录重建文件并重新建仓

## Iteration 10（阶段 2：事实解析与分块）
- Objective: md/json/txt 解析 + ChunkBudget 1024/128 分块（边界回溯、章节前缀、SHA-256 chunkHash）
- Verification: FactParsingChunkingTest 9 tests + 全套 32 tests 0 failures；commit 89f1c18
- 设计: commonmark+GFM tables 标题栈；JSON 展平并捕获 entityId/entityType；分块换行→句读→硬切回溯、overlap 128、标题变更即 flush

## Iteration 11（阶段 2：Embedding 抽象）
- Objective: EmbeddingClient 抽象 + MockEmbeddingClient（SHA-256 种子、单位归一）+ 维度守卫
- Verification: EmbeddingClientTest 5 tests + 全套 37 tests 0 failures
- 设计: copilot.embedding.type=mock|openai（matchIfMissing=mock）；EmbeddingVectors.requireDimensions 供向量库写入校验

## Current iteration
- Iteration: 12
- Objective: pgvector 写入与按 document_id 幂等删除（ChunkVectorStore，vectorJdbcTemplate，维度校验）
- Acceptance criteria: 真实 PG 容器集成测试：写入→余弦召回→按 document_id 删除→再写入幂等
- Planned files: .../knowledge/vector/ChunkVectorStore.java, 集成测试

## Next iteration
- Next smallest objective: 摄入状态机（UPLOADED→PARSING→CHUNKING→EMBEDDING→INDEXING→INDEXED|FAILED）串联 parse/chunk/embed/store
