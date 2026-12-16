# Design：辅导会话与双路向量检索

## Context

动机与范围见 `proposal.md`，外部行为契约见 `specs/tutoring-session/spec.md` 与 `specs/knowledge-retrieval/spec.md`。

当前仓库已有基础：
- PostgreSQL `public` schema 已通过 `backend/src/main/resources/db/schema.sql` 建好 `tutor_knowledge_points`、`tutor_study_sessions`、`tutor_session_messages` 与 `tutor_review_logs` 四张业务表，外键均配置 `ON DELETE CASCADE`（`tutor_study_sessions.point_id` 为 `ON DELETE SET NULL`）。
- `GuestCleanupService` 已预留 `protected void onUserDeleted(Long userId)` 扩展点，用于在删除过期游客前清理 PgVector 中的 `personal_point` 向量。
- `deploy/nginx.conf` 已为 `/api/` 配置 `proxy_buffering off`、`proxy_cache off` 与 `proxy_read_timeout 300s` 支持 SSE；`.env.example` 与 `deploy/docker-compose.yml` 已预留 `DEEPSEEK_API_KEY` 与 `DASHSCOPE_API_KEY`。
- 测试环境（`application-test.yml`）使用 H2（PostgreSQL 兼容模式）运行单元测试与 MockMvc 集成测试，不连接真实外部 LLM 或 PgVector。

## Goals / Non-Goals

**Goals:**
- 以 Spring AI 为底座接入 DeepSeek（流式讲解 + 结构化输出）、DashScope `text-embedding-v3`（向量化）与 PgVector（`vector` schema 双路检索）。
- 通过 Java 确定性状态机严格控制四阶段（`flashback` → `diagnose` → `explain` → `quiz`）与掌握状态跃迁，确保模型永远无法越权修改数据库状态。
- 实现个人知识基线动态注入（`TutorContextAdvisor`）与 5 篇原创 CS 公共教材的只读幂等入库。
- 实现对话与会话上下文全量持久化、页面刷新与搁置断点无缝恢复，以及游客会话与向量的严格隔离与过期清理。
- 保证离线 H2 测试环境可完整验证状态机、鉴权隔离、判分落库、去重、闪回与清理逻辑。

**Non-Goals:**
- 不引入 ReAct 自主代理循环、外部联网工具调用或每轮对话全量入向量库。
- 不在本变更中实现知识卡片（第 4 次）、间隔复习调度看板（第 5 次）与个人档案全景页（第 6 次）。
- 不修改现有 `user-auth`、`guest-experience`、`knowledge-baseline` 既有接口契约。

## Decisions

### 1. Spring AI 模型与向量接入架构

- **模型选型与客户端封装**：
  - 在 `backend/pom.xml` 引入 Spring AI 1.0.x BOM（适配 Spring Boot 3.5.0）。
  - 聊天/判分模型与向量模型使用**相互独立的端点与密钥配置**，避免共享 `base-url` 冲突：
    - 聊天与判分：引入 `spring-ai-starter-model-deepseek` 对接 DeepSeek（`https://api.deepseek.com`，默认模型 `deepseek-chat`，密钥取 `${DEEPSEEK_API_KEY}`）。分步讲解使用 `ChatClient.prompt()...stream().content()` 输出流；诊断卡点菜单生成、迁移题出题与小测验判分使用 Spring AI 结构化输出（`.entity(RecordClass.class)`）。
    - Embedding：通过独立的 OpenAI 兼容 Embedding 配置（禁用其 Chat 自动装配，仅启用 Embedding）指向 DashScope 端点（`https://dashscope.aliyuncs.com/compatible-mode/v1`，模型 `text-embedding-v3`，维度 `1024`，密钥取 `${DASHSCOPE_API_KEY}`）统一生成向量。
- **PgVector 双路存储布局**：
  - 使用 PostgreSQL `vector` schema 下的单张向量表 `vector.tutor_vector_store`（`initialize-schema: false`，不要求应用账号具备 `CREATE SCHEMA` 权限；仓库在 `backend/src/main/resources/db/pgvector-init.sql` 提供显式 DDL 脚本供数据库初始化一次即可）。
  - 通过 `metadata` 区分两类数据：
    - 公共教材：`source_type = "public_kb"`、`doc_slug`、`doc_version`、`title`、`domains`。全局只读，检索时固定过滤 `source_type == 'public_kb'`。
    - 个人知识点：`source_type = "personal_point"`、`user_id`（字符串/长整型一致规范）、`point_id`、`status`、`box`。按用户隔离，检索时强制过滤 `source_type == 'personal_point' && user_id == <currentUserId>`。
    - 个人知识点向量文档 ID 采用确定性规则（如 `UUID.nameUUIDFromBytes(("personal_point:" + userId + ":" + pointId).getBytes())`），更新知识点时先删旧 ID 再写入同 ID，保证不产生重复副本。
- **网关抽象与测试/无密钥降级**：
  - 定义 `TutorLlmGateway`（负责诊断、流式讲解、出题、判分）与 `KnowledgeVectorGateway`（负责 `public_kb` 入库与检索、`personal_point` 同步/检索/按 `userId` 删除）。
  - 生产环境由 `SpringAiTutorLlmGateway` 与 `PgVectorKnowledgeGateway` 实现；测试环境（H2）通过开关装配轻量可测 Stub（支持在集成测试中注入预设响应或按关键词/文本相似度检索），保证 `mvn test` 零外部依赖稳定运行。
- **替代方案考量**：
  - 方案 B：在单表之外为公共教材和个人知识点分别建两张向量表。未采用，因为 Spring AI `PgVectorStore` 默认单表配合 metadata filter 更简洁，且符合 `config.yaml` 中“PgVector 按 metadata 区分 `personal_point` 与 `public_kb`”的既有约定。

### 2. Java 确定性四阶段状态机设计

核心原则：**阶段字段 `tutor_study_sessions.phase`、会话状态 `tutor_study_sessions.status` 与知识点字段 `status` / `evidence` / `box` / `learned_at` / `next_review_date` / `user_words` 全部只由 Java 状态机写入**。

```text
启动会话 ──(高相似 && box < 4 && 距上次学会/复习 >= 3天)──▶ [flashback]
   │                                                          │
   │(其他情况)                                    remembered ─┼─▶ [explain] (绑定旧 pointId)
   ▼                                              forgot ─────┘
[diagnose] ──(选定卡点 & 完成去重确认)──▶ [explain] ──(用户触发进入小测验)──▶ [quiz]
                                              │                                  │
                                        (先到这 park)                  (答对/复述保底)
                                              ▼                                  ▼
                                          [parked]                          [completed]
                                        (前置缺口 block)
                                              ▼
                                          [blocked]
```

- **严格校验规则**：
  - `POST /api/sessions/{id}/flashback` 仅允许 `phase == flashback` 且 `status == active`。
  - `POST /api/sessions/{id}/checkpoint` 仅允许 `phase == diagnose` 且 `status == active`。
  - `POST /api/sessions/{id}/explain/stream` 仅允许 `phase == explain` 且 `status == active`。
  - `POST /api/sessions/{id}/quiz/start` 仅允许 `phase == explain` 且 `status == active`。
  - `POST /api/sessions/{id}/quiz/submit` 仅允许 `phase == quiz` 且 `status == active`。
  - `POST /api/sessions/{id}/park` 允许所有 `status == active` 且尚未完成小测验的会话。
  - `POST /api/sessions/{id}/block` 允许 `phase` 为 `explain` 或 `quiz` 且 `status == active` 的会话。
- **掌握度落库防高估规则**：
  - 模型判分结构化输出只返回：`passed`（是否通过）、`matchedPoints`（答对要点）、`missingPoints`（遗漏要点）、`feedback`（温和反馈/反例提示）、`aiNote`（细微纠偏建议）、`signals`（同类题识别信号）、`keyMaterial`（关键比方/示意图要点）。
  - Java 状态机根据模型判分结果 + 数据库原记录决定最终状态：
    - 当 `passed == true` 且模式为迁移题（`transfer`）：若该知识点原状态为 `learned` 且 `learnedAt != null` 且 `ChronoUnit.DAYS.between(learnedAt, LocalDate.now()) >= 1` 且本轮未使用提示（`!hintUsed`），则升级为 `mastered` 并插入 `tutor_review_logs(result="solid", via="session")`；否则上限记为 `learned`（`evidence = hintUsed ? "transfer_hinted" : "transfer_passed"`，`learnedAt = LocalDate.now()`，`nextReviewDate = LocalDate.now().plusDays(1)`）。
    - 当 `passed == true` 且模式为复述保底（`retell`）：记为 `learned`（`evidence = "retold"`）。
    - **`userWords` 保真**：直接取前端提交的用户作答原文，禁止用模型润色后的文本覆盖。

### 3. 个人知识基线动态注入（`TutorContextAdvisor`）

- 实现 `TutorContextAssembler` 与 Spring AI `TutorContextAdvisor`（实现 `CallAdvisor` 与 `StreamAdvisor`），在每次诊断、分步讲解、出题前读取并拼装当前用户的个人知识快照：
  - 6 领域档位（来自 `tutor_profiles.tiers_json`；未定级用户按全 `L0` 兜底；跨领域知识点取所涉领域最低档位）；
  - 默认已知词（由 `DefaultVocabCatalog.previewVocab(tiers)` 累加计算并剔除 `uncheckedVocab`）与已学知识点（`mastered`、`learned`）；
  - 必须解释的未知词（`unknown`、`parked`、`blocked` 知识点）；
  - 熟悉编程语言（`languages`）与讲解方式偏好（`scaffolds`）；
  - 禁用词替换规则（`bannedWords`：`bad` → `good`，保留 `except` 例外术语）与防高估边界（`boundaries`）；
  - 公共教材检索片段（`public_kb` Top-K，只读注入因果链参考）与已学知识关联提示（非完整闪回时的一句话关联提醒）。
- 讲解系统提示词强制约束：每轮只推进 1 个逻辑步骤、短句分段、结尾留低门槛微互动问题、严守禁用词与术语解释优先级。

### 4. 5 篇原创公共教材组织与幂等入库

- 教材源文件置于 `backend/src/main/resources/kb/`，共 5 篇 Markdown：
  1. `01-copy-on-write.md`（写时复制）
  2. `02-virtual-memory-page-table.md`（虚拟内存与页表）
  3. `03-tcp-time-wait.md`（TCP TIME_WAIT）
  4. `04-bplus-tree-index-lookup.md`（B+ 树索引与回表）
  5. `05-isolation-gap-lock-phantom-read.md`（隔离级别与间隙锁/幻读）
- 编写规范：依据公开一手技术规范与官方文档机制（如 Linux 内核文档、RFC 9293、MySQL InnoDB 官方文档）完全原创撰写因果链、常见误区、典型场景与识别信号，正文不粘贴原文，文末注明公开出处。
- 入库策略：`PublicKbIngestionRunner` 在应用启动后（当 `app.vector.pgvector-enabled=true` 时）读取 5 篇教材，计算内容 SHA-256 作为 `doc_version`，若向量库中对应 `doc_slug` + `doc_version` 已存在则跳过，否则按语义小节切块并写入 `source_type = "public_kb"`。

### 5. 会话持久化、API 契约与前端 SSE 交互

- **会话上下文持久化**：`tutor_study_sessions.context_json` 持久化结构化对象 `SessionContextData`，包含 `flashbackCandidate`、`relatedHints`、`overview`、`stickingOptions`、`selectedStickingPoint`、`stepIndex`、`estimatedSteps`、`quizPrompt`、`quizRubric`、`hintUsed`、`flashbackForgot`、`profileInitialized`。前端刷新页面时调用 `GET /api/sessions/{sessionId}` 即可完整恢复当前阶段与 UI 组件状态，结合 `tutor_session_messages` 还原全部历史消息。
- **REST & SSE 接口清单**（全部受 JWT 鉴权保护并强制校验 `userId` 归属）：
  - `GET /api/sessions`：返回近期会话列表与未完成知识点列表（`in_progress` / `parked` / `blocked`）。
  - `POST /api/sessions`：提交问题创建新会话（执行个人检索 + 闪回判定或卡点菜单生成）。
  - `GET /api/sessions/{sessionId}`：获取会话详情（阶段、上下文、绑定知识点、全部消息）。
  - `POST /api/sessions/resume/{pointId}`：从 `in_progress` / `parked` / `blocked` 知识点恢复或新建续学会话并加载原 `breakpoint`。
  - `POST /api/sessions/{sessionId}/flashback`：提交闪回决策（`remembered` / `forgot`）。
  - `POST /api/sessions/{sessionId}/checkpoint`：确认所选卡点与去重绑定（`pointId` / `forceNew`），推进至 `explain`。
  - `POST /api/sessions/{sessionId}/explain/stream`：SSE 流式分步讲解（事件：`meta` / `delta` / `done` / `error`），流结束后持久化本轮用户消息与助手消息。
  - `POST /api/sessions/{sessionId}/quiz/start`：从 `explain` 推进至 `quiz` 并生成微变式迁移题（含内部必答要点，不直接暴露给前端）。
  - `POST /api/sessions/{sessionId}/quiz/submit`：提交迁移题或复述作答，调用结构化判分并经状态机落库。
  - `POST /api/sessions/{sessionId}/park`：小测验前搁置并保存精确 `breakpoint`。
  - `POST /api/sessions/{sessionId}/block`：前置断层熔断，保存 `stuckReason` 与 `blockedBy`。
- **前端工作台（`WorkspaceView.vue`）**：
  - 使用 `fetch` + `ReadableStream` 消费 `POST /api/sessions/{id}/explain/stream`，携带 `Authorization: Bearer <token>` 请求头；若返回 401 复用现有登出跳转 `/login` 逻辑。
  - 主界面分为左侧会话/未完成知识点栏、顶部四阶段步骤条与状态栏、中间阶段感知对话与交互区（闪回对比卡、多选卡点菜单、流式讲解区与快捷操作按钮、小测验作答与判分反馈卡）。

### 6. 游客隔离与向量清理

- 游客创建时的种子知识点不强制在登录请求事务内同步调外部 Embedding API（避免外网抖动拖慢或阻断「一键游客体验」）；首次发起个人检索时按需同步该用户尚未向量化的知识点，并支持数据库关键词相似度回退。
- 在 `GuestCleanupService#onUserDeleted(Long userId)` 中调用 `KnowledgeVectorGateway.deleteByUserId(userId)`，仅清理该游客的 `personal_point` 向量；随后数据库级联删除 `tutor_users` 及其关联的 `tutor_study_sessions`、`tutor_session_messages`、`tutor_knowledge_points`、`tutor_review_logs`。

## Risks / Trade-offs

- **[大模型结构化输出字段缺失或 JSON 解析失败]** → 使用 Spring AI Structured Output + 显式 Schema 约束，并在服务层校验必填字段；解析失败时返回可重试的友好错误提示而不污染会话阶段与知识点状态。
- **[SSE 流式输出中途网络断开导致消息半截]** → 仅在流正常完成（`onComplete`）时原子持久化本轮用户与助手消息并递增 `stepIndex`；异常中断时推送 `error` 事件且不推进步骤号，允许用户重发当前步骤。
- **[生产数据库账号无 `CREATE SCHEMA` 权限导致 PgVector 启动失败]** → 配置 `initialize-schema: false`，将 `vector.tutor_vector_store` DDL 独立为 `pgvector-init.sql` 并在部署文档说明，应用启动时不做 `CREATE SCHEMA` 操作。
- **[PgVector 向量库中游客高频体验产生残留向量]** → 通过 `GuestCleanupService#onUserDeleted` 定时任务统一清理过期游客的 `personal_point` 向量，并在集成测试中专门验证清理不影响其他用户与 `public_kb`。

## Migration Plan

1. 在目标 PostgreSQL 实例中确认 `vector` 扩展已启用且 `vector` schema 已存在，执行 `backend/src/main/resources/db/pgvector-init.sql` 创建 `vector.tutor_vector_store` 表与索引。
2. 在运行环境 `.env` 中配置 `DEEPSEEK_API_KEY` 与 `DASHSCOPE_API_KEY`（严禁提交到仓库）。
3. 启动后端服务，确认 `PublicKbIngestionRunner` 幂等导入 5 篇公共教材日志正常，并通过前端 `/workspace` 完成一次端到端会话验收。
4. 回滚策略：本次变更未对既有表结构做破坏性修改，若需回滚仅需回退代码镜像，既有用户、档案与种子数据完全不受影响。
