# Design：知识卡片（knowledge-cards）

## Context

当前仓库已完成第 1～3 次变更（账号与游客体验、定级档案、辅导会话），详见 `proposal.md`。现有底座中与本次变更直接相关的现状如下：

- **数据表已预置**：`backend/src/main/resources/db/schema.sql` 中已存在 `public.tutor_review_cards` 表及对应的 `TutorReviewCard` 实体与 `TutorReviewCardMapper`，外键 `user_id -> tutor_users(id) ON DELETE CASCADE` 与 `primary_point_id -> tutor_knowledge_points(id) ON DELETE CASCADE` 已就位，但尚无 `(user_id, primary_point_id)` 唯一索引。
- **游客种子数据已存在旧版 `back_json`**：`GuestSeedDataFactory.buildSeedReviewCards` 已为每个新游客写入 3 张种子卡片，其 `back_json` 当前包含 `causalChain`、`diagram`、`misconception`、`signals`，尚未拆分出独立的 `standard` 与 `reality` 字段。
- **AI 网关与离线 Stub 模式已成熟**：`TutorLlmGateway` 通过 `app.ai.llm-enabled` 切换 `SpringAiTutorLlmGateway`（DeepSeek + `TutorContextAdvisor`）与 `StubTutorLlmGateway`（离线单测/演示），所有结构化输出统一经 `StructuredOutputValidator` 校验。
- **前端路由与依赖**：`frontend/src/router/index.ts` 中 `/cards` 目前指向 `PlaceholderModuleView`；`frontend/package.json` 尚未安装 `mermaid`。

## Goals / Non-Goals

**Goals:**
- 在不新增业务表的前提下，完整支持单卡与多卡拆分预览、用户编辑确认落库、同知识点原地更新（不重复建卡）与正反面阅读。
- 保证 `userWords` 与 `aiNote` 永远实时读取自主知识点记录，彻底消除卡片副本漂移。
- 保证模型只生成结构化草稿，所有资格判断、字段校验、关联点归属校验与落库写入均由 Java 确定性逻辑控制，且绝不触碰知识点的掌握状态（`status`）与复习盒子（`box`）。
- 前端优先使用 Mermaid 渲染关键图，任何语法解析失败都平滑降级为纯文本，不阻断编辑、保存与阅读。
- 保障所有接口在离线 Stub 模式下可完整跑通单元与集成测试，且严格验证跨用户拒绝与游客过期级联清理。

**Non-Goals:**
- 不实现莱特纳复习调度算法、每日待复习看板与三阶渐进复习流程（第 5 次变更）。
- 不实现卡片删除、合并、历史版本撤销或 PDF 导出。
- 不将本机技能中的 Markdown 文件导出（`~/.cs-tutoring/cards/*.md`）或 Python 脚本搬进后端。

## Decisions

### 1. 数据表复用与单知识点单卡约束
- **选择**：直接复用 `public.tutor_review_cards`，在 `schema.sql` 中补充唯一索引：
  ```sql
  CREATE UNIQUE INDEX IF NOT EXISTS uk_tutor_cards_user_primary_point
      ON tutor_review_cards (user_id, primary_point_id);
  ```
- **理由**：同时在 Java 服务层（按 `(userId, primaryPointId)` 查询执行 insert 或 update）与数据库唯一索引两层兜底「一个知识点一张卡」，防止并发确认提交产生重复卡片；已有 `ON DELETE CASCADE` 天然满足游客过期清理。
- **备选方案**：允许一个知识点建多张卡并用版本号区分——不符合「一知识点一卡、重学更新原卡」的产品决定，也会增加第 5 次复习调度时的歧义，故放弃。

### 2. `back_json` 结构与不漂移的 `userWords` / `aiNote` 实时投影
- **选择**：`tutor_review_cards.back_json` 仅存储卡片自身的结构化背面内容：
  ```json
  {
    "standard": "标准说法（精炼准确的原理总结）",
    "causalChain": ["步骤 1", "步骤 2", "步骤 3"],
    "diagram": "graph LR\n  A[...] --> B[...]",
    "misconception": "原来以为的误区",
    "reality": "实际上的真相",
    "signals": ["同类题识别信号 1", "同类题识别信号 2"]
  }
  ```
  - **严格禁存副本**：序列化写入 `back_json` 时不包含 `userWords` 与 `aiNote` 字段。
  - **实时投影**：查询卡片列表、单卡详情及生成预览时，由 `CardService` 批量加载对应的 `TutorKnowledgePoint`，将主知识点的 `userWords`、`aiNote` 实时组装到响应 DTO 的 `back.userWords` 与 `back.aiNote` 中。
  - **向后兼容与种子升级**：同步更新 `GuestSeedDataFactory.buildSeedReviewCards` 补齐 `standard` 与 `reality` 字段；同时在 `CardBackContent` 反序列化工具中兼容旧数据：若历史记录缺少 `standard` 或 `reality`，统一按空串读取（不臆造内容、不报错，也不做存量回填），若存在 `chain` 别名也可兼容读取；用户后续确认更新时仍须按必填规则补全 `standard`，否则返回 HTTP 400。
- **备选方案**：在 `back_json` 中缓存 `userWords` / `aiNote` 并在每次小测验更新知识点时同步改写卡片——会引入跨模块双向写入和漂移风险，明确违背需求，故放弃。

### 3. API 契约与两步式「预览 → 确认保存」工作流
- **选择**：新增 `CardController`，统一挂在 `/api/cards` 路径下，所有接口沿用现有 controller 的 `requireUserId()` 私有辅助（基于 `UserContext.getUserId()` 取当前 JWT 用户，未登录返回 401）：
  - `GET /api/cards`：列出当前用户全部卡片（支持可选 `keyword`、`domain` 过滤），按 `updatedAt DESC` 排序，每条返回主知识点摘要、关联知识点摘要、正面与完整背面（含实时 `userWords`、`aiNote`）。
  - `GET /api/cards/{cardId}`：获取当前用户单张卡片详情，跨用户或不存在返回 HTTP 404。
  - `GET /api/cards/candidates`：返回当前用户全部知识点列表，附带 `status`、`eligible`（仅 `learned`/`mastered` 为 `true`）、`ineligibleReason`、`hasCard`、`existingCardId`、`domains`、`updatedAt`，供前端「发起制卡」选择器展示并按状态引导。
  - `POST /api/cards/preview`：请求体包含 `pointIds: List<Long>`（必填，1~5 个；单知识点生成单张预览，多选时每个知识点生成一张独立预览卡）以及可选 `sessionId: Long`（若从辅导会话跳转而来，附带近期对话摘要辅助提炼）。
    - Java 端先校验可选 `sessionId` 归属当前用户：不存在或跨用户返回 HTTP 404，且不得读取其消息或送入模型；再校验 `pointIds` 数量为 1~5（为空或超过 5 个返回 HTTP 400，不调用模型且不落库），逐一校验所有 `pointIds` 归属当前用户（跨用户直接 404）且状态均为 `learned` 或 `mastered`（任一不满足返回 HTTP 400 并明确提示「先完成小测验或等学会后再做卡」）。
    - 校验通过后，针对每个知识点调用 `TutorLlmGateway.generateCardDraft(...)` 获取结构化草稿；若请求含多个知识点，系统确定性地为每张预览卡的 `relatedPointIds` 自动填充本次拆分的其余知识点 ID（并保留原卡已有合法关联点），同时标注每张卡的 `action` 为 `create` 或 `update`（附 `existingCardId`）。
    - 本接口为只读预览，**不写库、不改状态**。
  - `POST /api/cards/confirm`：请求体包含 `cards: List<ConfirmCardItem>`（每项含 `primaryPointId`、`relatedPointIds`、`slug`、`title`、`front`、`back`）。
    - Java 端在事务内逐张执行确定性校验：
      1. 请求内不能包含重复的 `primaryPointId`；
      2. 每个 `primaryPointId` 必须属于当前用户且状态为 `learned` 或 `mastered`；
      3. `relatedPointIds` 中每个 ID 必须属于当前用户（跨用户直接 404），自动剔除自身 ID 并去重；
      4. `title`、`front`、`back.standard` 非空，`back.causalChain` 至少包含 1 条非空步骤；`slug` 若留空则由服务端按知识点名称/ID 确定性生成规范 slug；
      5. `back.diagram` 允许为 Mermaid 语法或纯文本（不做强制 Mermaid 语法阻断，确保纯文本降级可正常保存）。
    - 校验通过后按 `(userId, primaryPointId)` 执行 upsert：已有卡则更新 `title`、`slug`、`front`、`backJson`、`relatedPointIdsJson`、`updatedAt` 并保持原 `id` 与 `createdAt`；无卡则插入新记录。全程**不修改 `tutor_knowledge_points` 的 `status`、`box` 或 `nextReviewDate`**。
- **备选方案**：在服务端内存/Redis 中暂存预览草稿 ID 再确认——会增加无状态服务复杂度，且用户在前端直接修改表单字段后再提交完整 payload 更透明可控，Java 端二次校验已足够安全。

### 4. 结构化制卡输出与离线 Stub 支持
- **选择**：在 `TutorLlmGateway` 新增：
  ```java
  CardDraftResult generateCardDraft(CardDraftRequest request);
  ```
  - `SpringAiTutorLlmGateway` 通过 `chatClient.prompt().user(...).advisors(...).call().entity(CardDraftResult.class)` 调用 DeepSeek Structured Output，注入 `TutorContextAdvisor`（确保禁用词、档位与个人知识基线生效），并引导模型优先输出简洁合法的 Mermaid `diagram`（如 `graph LR` / `flowchart TD` / `sequenceDiagram`）。
  - `StubTutorLlmGateway` 提供确定性离线卡片草稿（针对不同知识点生成合法 Mermaid 示意图、完整因果链、误区对比与同类题信号，并支持单测注入 `nextCardDraft` 或 `throwParseError` 模拟异常）。
  - `StructuredOutputValidator.validateCardDraft(...)` 统一校验模型输出：`title` / `front` / `standard` 缺失或为空、`causalChain` 无至少 1 条非空步骤时抛出 HTTP 502（`BusinessException`），不向下游返回残缺草稿；`diagram` / `misconception` / `reality` / `signals` 可为空，但预览与响应中 MUST 保留这些字段。

### 5. 前端 `/cards` 页面与 Mermaid 容错渲染
- **选择**：
  - 在 `frontend` 安装 `mermaid`（独立封装 `MermaidDiagram.vue` 组件）。
  - `MermaidDiagram.vue` 初始化 `mermaid.initialize({ startOnLoad: false, securityLevel: 'strict', theme: 'neutral' })`，每次 `code` 变化时在 `try { const { svg } = await mermaid.render(uniqueId, trimmed) } catch { fallbackToPlainText = true }` 中异步渲染：
    - 成功：安全渲染 SVG，并提供「查看源码 / 渲染图」轻量切换方便用户核对；
    - 失败或为空/纯文本字符图：自动降级为等宽 `<pre>` 纯文本块并展示温和提示（「已按纯文本展示示意图」），绝不抛出未捕获异常，也不阻断预览编辑与确认保存。
  - `CardsView.vue` 采用「左侧卡片列表（含搜索与领域筛选）+ 右侧正反面阅读区（支持正面场景题 / 背面完整结构切换或翻转）」两栏布局；背面关联知识点以标签展示，点击已有卡片的标签定位到该卡片，无卡时仅展示标签与摘要、不跳转；顶部提供「生成 / 更新知识卡片」主按钮，打开 `CardPreviewDrawer.vue`：
    1. 第一步：从候选列表选择 1~5 个 `learned`/`mastered` 知识点（未学会知识点灰显并显示原因提示，不可勾选发起）；系统不推断前置关系，多选即为一次多卡拆分；
    2. 第二步：调用 `POST /api/cards/preview` 获取预览清单，用户可逐张切换查看正反面、实时编辑标题/正面/标准说法/因果链/关键图（即时预览 Mermaid 或纯文本降级）/误区对比/同类题信号，或移除不需要的草稿卡；
    3. 第三步：点击「确认保存」调用 `POST /api/cards/confirm`，保存成功后刷新卡片列表并定位至新保存/更新的卡片。
  - 在 `QuizPanel.vue` 小测验完成态（`session.status === 'completed'` 且主知识点为 `learned`/`mastered`）增加「生成知识卡片」快捷按钮并通过事件通知 `WorkspaceView.vue`（携带 `pointId` 与 `sessionId`）；由 `WorkspaceView.vue` 用 `router.push` 跳转至 `/cards?pointId=...&sessionId=...`，不在 `WorkspaceView.vue` 重复放置按钮，`CardsView.vue` 读取 query 后自动打开 `CardPreviewDrawer.vue` 并预选该知识点。

## Risks / Trade-offs

- **[Risk] 模型输出的 Mermaid 语法偶发包含未转义特殊字符导致前端解析失败** → **Mitigation**：Prompt 中约束使用简洁标准 Mermaid 节点语法；前端 `MermaidDiagram.vue` 全量捕获解析异常并无感降级为等宽纯文本，且不阻断保存与阅读。
- **[Risk] 多卡拆分时串联调用多次 LLM 可能增加预览等待时间** → **Mitigation**：单次预览限制最多 5 个知识点，前端在预览生成阶段提供明确加载态；离线测试走 `StubTutorLlmGateway` 毫秒级响应。
- **[Risk] 存量数据库中已生成的游客种子卡片缺少 `standard` / `reality` 字段** → **Mitigation**：更新 `GuestSeedDataFactory` 补齐完整字段供后续游客使用，同时后端 `CardBackContent` 反序列化对缺失字段做安全兜底，保证旧记录读取零报错。
- **[Risk] 前端直接传入伪造或跨用户的 `relatedPointIds` 或未学会 `primaryPointId`** → **Mitigation**：`POST /api/cards/confirm` 不信任前端预览状态，每次保存都在 Java 服务层重新查询数据库校验归属与 `learned`/`mastered` 状态。

## Migration Plan

1. 在 `backend/src/main/resources/db/schema.sql` 中以幂等语句 `CREATE UNIQUE INDEX IF NOT EXISTS uk_tutor_cards_user_primary_point ON tutor_review_cards (user_id, primary_point_id);` 增加唯一索引（开发环境启动自动执行，已有库需先确认无重复主知识点卡片）。
2. 无需数据迁移脚本；`CardBackContent` 反序列化兼容既有游客种子数据格式（缺失 `standard`/`reality` 读取为空串），新创建的游客将直接写入完整字段。
3. 回滚策略：若需回退，需还原新增的卡片接口与前端 `/cards` 路由映射，并执行 `DROP INDEX IF EXISTS uk_tutor_cards_user_primary_point;` 移除新增唯一索引；既有 `tutor_review_cards` 表字段未发生破坏性变更。
