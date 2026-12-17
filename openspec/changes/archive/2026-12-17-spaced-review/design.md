# Design：间隔复习（spaced-review）

## Context

前四次变更已完成用户认证与独立游客账号、6 领域知识基线定级、四阶段辅导会话与结构化知识卡片（`tutor_knowledge_points`、`tutor_review_cards`、`tutor_review_logs` 均已建表并运行）。本次变更（动机见 `proposal.md` - Why，行为契约见 `specs/spaced-review/spec.md`）需要在不修改既有制卡与辅导状态机行为的前提下，落地基于已保存知识卡片的莱特纳 6 盒间隔复习看板、三阶渐进唤醒流程与前端 `/review` 工作台。

关键约束：
- 掌握状态、复习盒子、下次复习日期与三阶解锁状态 MUST 完全由 Java 确定性状态机写入，大模型仅负责作答判分与三阶重讲引导。
- 复用已有知识卡片正反面（`CardBackContent`）及实时来自知识点的 `userWords`/`aiNote`，不再实现第二套制卡逻辑。
- 离线 Stub 模式（`app.ai.llm-enabled=false`）必须不依赖外部大模型即可跑通完整复习闭环与自动化测试。
- 必须严格按 JWT `userId` 隔离数据，并兼容独立游客账号 24 小时过期级联清理。

## Goals / Non-Goals

**Goals:**
- 建立纯确定性的 `ReviewStateMachine`，统一管理莱特纳 6 盒间隔（1/3/7/16/35/90 天）与 4 种结果落库规则。
- 在服务端严格按阶段裁剪响应字段，确保第一阶绝不泄露背面、第二阶仅暴露关键图与误区、第三阶才展示完整背面与因果链重讲引导。
- 通过单事务即时保存，确保每完成一张卡片即刻更新 `tutor_knowledge_points`、`tutor_review_logs` 与个人向量文档。
- 以最小幂等 DDL 演进现有数据库，不破坏第 1~4 次变更产生的任何既有数据与测试。
- 在 `/review` 替换占位页，并在 `/cards` 与 `/workspace` 提供无侵入的复习入口。

**Non-Goals:**
- 不改动 `CardService` / `/api/cards/**` 的制卡流程与数据结构。
- 不实现个人档案 6 领域雷达图与统计页（留待第 6 次变更 `profile-dashboard`）。
- 不实现 PDF 导出、操作撤销（Undo）与对比评测实验。
- 不在复习阶段提供自由多轮聊天式讲解；重讲卡住时通过 `blocked` 状态引导回 `/workspace` 辅导工作台重新拆解。

## Decisions

### 决策 1：莱特纳 6 盒确定性 Java 状态机（`ReviewStateMachine`）

新增独立无状态组件 `com.joychen.getittutor.review.ReviewStateMachine`，定义固定间隔映射：

| 盒子（`box`） | 1 | 2 | 3 | 4 | 5 | 6 |
| --- | --- | --- | --- | --- | --- | --- |
| 复习间隔（天） | 1 | 3 | 7 | 16 | 35 | 90 |

四类完成结果的确定性状态转移如下（均以服务端 `LocalDate today` 计算）：

| 触发条件 | `result` | 原 `status` | 新 `status` | 新 `box` | 新 `nextReviewDate` | 其他字段更新 |
| --- | --- | --- | --- | --- | --- | --- |
| 第 1 阶不靠提示答对 | `solid` | `learned`（`today - learnedAt >= 1` 天） | `mastered` | `min(box + 1, 6)` | `today + INTERVAL[newBox]` | `lastReviewResult = "solid"` |
| 第 1 阶不靠提示答对 | `solid` | `learned`（同日 `today - learnedAt == 0`） | `learned` | `min(box + 1, 6)` | `today + INTERVAL[newBox]` | `lastReviewResult = "solid"`（防止同日提前复习绕过隔天升级规则） |
| 第 1 阶不靠提示答对 | `solid` | `mastered` | `mastered` | `min(box + 1, 6)` | `today + INTERVAL[newBox]` | `lastReviewResult = "solid"`（`box >= 4` 自然与 `TutoringStateMachine` 免完整闪回阈值对齐） |
| 第 2 阶借助提示答对 | `rusty` | `learned` / `mastered` | 保持原状 | `max(box - 1, 1)` | `today + INTERVAL[newBox]` | `lastReviewResult = "rusty"`（下次到期自动归入「急需巩固」） |
| 第 3 阶重讲后能复述 | `forgotten` | `learned` / `mastered` | `learned` | `1` | `today + 1` | `lastReviewResult = "forgotten"`；原为 `mastered` 时 `learnedAt = today` |
| 第 3 阶重讲后仍不能复述 / 主动标记卡住 | `forgotten` | `learned` / `mastered` | `blocked` | `1` | `null`（退出到期调度） | `lastReviewResult = "forgotten"`；写入 `stuckReason`（默认「复习时遗忘，三阶重讲后仍无法独立复述」） |

- **备选方案与取舍**：曾考虑在 `blocked` 时将 `box` 置为 `0`（借鉴本机脚本），但检查现有 `schema.sql`（`box INT NOT NULL DEFAULT 1`）与 `GuestSeedDataFactory`（`blocked` 知识点使用 `box = 1, nextReviewDate = null`）后，统一保持 `box = 1` 且 `nextReviewDate = null`，既避免非法盒子值 `0` 污染范围校验，又与既有种子数据完全一致。

### 决策 2：待复习看板分类与「今日待复习数」规则

`GET /api/reviews/board?domain=&keyword=` 的计算规则完全确定：
1. **可复习卡片池**：查询当前用户名下全部 `tutor_review_cards`，关联其 `primary_point_id` 对应的 `tutor_knowledge_points`，仅保留 `status ∈ {learned, mastered}` 的记录。
2. **到期判定**：`nextReviewDate == null || !nextReviewDate.isAfter(today)`（含 `nextReviewDate` 为空的历史数据兜底）视为今日到期。
3. **「今日待复习数」（`dueTodayCount`）**：未加筛选条件时的全量到期已制卡数量（若传了筛选条件，同时返回 `filteredDueCount` 便于前端展示筛选结果数，确保顶部「今日待复习数」始终反映用户当日总待复习量）。
4. **三块分区**：
   - **急需巩固（`urgent`）**：满足到期条件，且 `status == "learned"` 或 `lastReviewResult ∈ {"rusty", "forgotten"}`；按 `nextReviewDate ASC, box ASC, cardId ASC` 排序。
   - **到期（`due`）**：满足到期条件且不属于「急需巩固」的项（即 `status == "mastered"` 且最近结果非 `rusty`/`forgotten`）；按 `nextReviewDate ASC, box ASC, cardId ASC` 排序。
   - **按领域汇总（`byDomain`）**：遍历当前所有到期卡片，对其主知识点的 `domains` 逐一累计到期数与急需巩固数，按固定 6 领域顺序（`code`, `dsa`, `systems`, `network`, `database`, `tooling`）输出（多领域卡片在各自所属领域均计数，但总待复习数 `dueTodayCount` 按卡片去重计数）。
5. **辅助轻提醒（不混入复习队列）**：
   - `uncardedDuePoints`：当前用户状态为 `learned`/`mastered`、已到期但尚无 `tutor_review_cards` 的知识点列表，引导用户去 `/cards` 制卡。
   - `unfinishedPoints`：状态为 `in_progress`/`parked`/`blocked` 的知识点计数与摘要，引导用户回 `/workspace` 继续。
6. **游客预置种子数据的初始表现**：保持现有 `GuestSeedDataFactory` 不变以与 `guest-experience` 规格及测试 100% 兼容。新创建的游客默认含 2 张到期卡（`TCP TIME_WAIT` 与 `B+ 树索引与回表查询`，均为 `learned`），初次进入 `/review` 时「急需巩固」为 2 张、「到期」为 0 张（展示清晰空态）、「按领域汇总」覆盖 4 个领域；后端测试中需额外构造 `mastered` 到期项覆盖「到期」区非空场景。

### 决策 3：数据库模型复用与幂等迁移方案

复用 `tutor_knowledge_points`（已有 `box`、`next_review_date`、`last_review_result`、`status`、`learned_at`、`stuck_reason`、`user_words`、`ai_note`，无需新增列）与 `tutor_review_cards`（无需新增列），仅做两项最小演进（全部使用同时兼容 PostgreSQL 与测试环境 H2 `MODE=PostgreSQL` 的幂等 DDL 写入 `backend/src/main/resources/db/schema.sql`）：

1. **复用并扩展 `tutor_review_logs`**：
   - 保留原有 `id, user_id, point_id, result, via, note, reviewed_at`，兼容第 3 次变更写入的 `via = 'session'` 日志。
   - 在 `CREATE TABLE IF NOT EXISTS tutor_review_logs` 定义中同步包含以下 6 个可空审计列（覆盖全新数据库与 H2 测试库），并在表定义后紧随不含重复外键约束的幂等 `ALTER TABLE tutor_review_logs ADD COLUMN IF NOT EXISTS ...` 语句（覆盖既有 PostgreSQL 实例升级）：
     - `card_id BIGINT`
     - `box_before INT`
     - `box_after INT`
     - `status_before VARCHAR(32)`
     - `status_after VARCHAR(32)`
     - `stage_reached SMALLINT`
   - 间隔复习写入时统一 `via = 'review'`。
2. **新增轻量级 `tutor_review_items` 表**（持久化进行中的三阶解锁状态与刷新恢复）：
   ```sql
   CREATE TABLE IF NOT EXISTS tutor_review_items (
       id BIGSERIAL PRIMARY KEY,
       user_id BIGINT NOT NULL REFERENCES tutor_users(id) ON DELETE CASCADE,
       point_id BIGINT NOT NULL REFERENCES tutor_knowledge_points(id) ON DELETE CASCADE,
       card_id BIGINT NOT NULL REFERENCES tutor_review_cards(id) ON DELETE CASCADE,
       stage SMALLINT NOT NULL DEFAULT 1,
       status VARCHAR(32) NOT NULL DEFAULT 'active',
       result VARCHAR(32),
       walkthrough_text TEXT,
       last_feedback_json JSONB NOT NULL DEFAULT '{}',
       created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
       updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
   );
   CREATE INDEX IF NOT EXISTS idx_tutor_review_items_user_status
       ON tutor_review_items (user_id, status, updated_at);
   ```
   - **备选方案与取舍**：曾考虑不建新表、仅靠前端状态管理 `stage = 1/2/3`，但纯前端控制无法在服务端裁剪背面字段（打开 DevTools 即可看到全部答案），也无法防止跳阶提交或页面刷新丢失当前阶段。引入单表 `tutor_review_items` 成本极低，且通过 `ON DELETE CASCADE` 自动纳入游客过期清理。
   - 当用户对同一 `cardId` 再次调用 `POST /api/reviews/start` 时，若该用户对该卡已存在 `status = 'active'` 的复习项，则直接复用返回（实现刷新/重入无缝恢复），否则新建 `stage = 1` 的复习项。

### 决策 4：REST 接口设计与三阶严格字段裁剪

统一挂载在 `/api/reviews`（均受 JWT 鉴权保护）：

| 接口 | 方法 | 职责与阶段裁剪规则 |
| --- | --- | --- |
| `/api/reviews/board` | `GET` | 查询待复习看板（`dueTodayCount`、`urgent`、`due`、`byDomain`、`activeItems`、`uncardedDuePoints`、`unfinishedPoints`），支持 `domain`、`keyword` 参数 |
| `/api/reviews/start` | `POST` | 请求体 `{ cardIds: number[] }`（1~20 张）；校验归属与主知识点为 `learned`/`mastered`，为每张卡创建或恢复 `active` 复习项并返回列表 |
| `/api/reviews/items/{itemId}` | `GET` | 读取单个复习项当前视图（按 `stage` 裁剪返回字段，支持页面刷新恢复） |
| `/api/reviews/items/{itemId}/unlock` | `POST` | 状态机严格推进 `stage`：`1 → 2` 解锁 `stage2Hint`；`2 → 3` 生成/返回 `walkthrough` 并解锁 `fullBack`；`stage >= 3` 或 `completed` 返回 HTTP 400 |
| `/api/reviews/items/{itemId}/submit` | `POST` | 请求体 `{ answer: string }`；调用 `TutorLlmGateway.gradeReviewAnswer` 判分：第 1/2 阶通过立即提交 `solid`/`rusty` 并解锁 `fullBack`；第 1/2 阶未通过返回逐点反馈且保持当前阶段；第 3 阶通过立即提交 `forgotten`（可复述），第 3 阶未通过由状态机强制转为 `blocked` 并立即保存 |
| `/api/reviews/items/{itemId}/mark-blocked` | `POST` | 请求体 `{ stuckReason?: string }`；仅允许 `stage = 3` 且 `status = 'active'` 调用，直接经状态机将知识点记为 `blocked` 并立即保存（避免用户明明没懂还被迫胡乱输入） |
| `/api/reviews/logs` | `GET` | 查询当前用户最近复习日志（默认最近 20 条，含 `limit` 参数上限 50） |

**响应字段裁剪契约（`ReviewItemDto`）**：
- `stage == 1 && status == "active"`：`front` 非空；`stage2Hint = null`；`fullBack = null`；`walkthrough = null`。
- `stage == 2 && status == "active"`：`front` 非空；`stage2Hint = { diagram, misconception }`（`misconception` 为空时兜底使用主知识点 `stickingPoint`）；`fullBack = null`；`walkthrough = null`。
- `stage == 3 || status == "completed"`：返回完整 `fullBack`（复用 `CardBackContent` 解析，其中 `userWords` 与 `aiNote` 每次读取时实时投影自 `tutor_knowledge_points`）及 `walkthrough`（第 3 阶解锁时生成并缓存在 `tutor_review_items.walkthrough_text`）。

### 决策 5：AI 判分、三阶因果链带练与离线 Stub 方案

在 `TutorLlmGateway` 新增两个结构化输出方法：
1. `ReviewGradeResult gradeReviewAnswer(ReviewGradeRequest request)`：
   - 入参含 `userId`、`pointName`、`stage`（1/2/3）、`front`、`standard`、`causalChain`、`userAnswer`。
   - 输出 `ReviewGradeResult(boolean passed, List<String> matchedPoints, List<String> missingPoints, String feedback)`，经 `StructuredOutputValidator.validateReviewGrade(...)` 校验；提示词明确约束模型只做因果要点对照判分、严禁输出或修改状态/盒子。
2. `String generateReviewWalkthrough(ReviewWalkthroughRequest request)`：
   - 入参含 `userId`、`pointName`、`standard`、`causalChain`、`misconception`、`reality`。
   - 输出 3 句以内的简明中文因果链带练文本并引导用户复述；若模型异常或空串，服务端兜底使用 `causalChain` 确定性组装，保证第三阶永不卡死。
3. **离线 Stub 模式（`StubTutorLlmGateway`）**：
   - `gradeReviewAnswer`：默认按作答有效性（非空且长度 ≥ 10，或包含核心关键词）确定性判定通过/未通过，并暴露 `setNextReviewGrade(...)` 供单元测试精确注入任意判分分支。
   - `generateReviewWalkthrough`：基于卡片 `causalChain` 与 `standard` 确定性生成 3 句因果链带练并附复述提示，不发起任何外部请求。

### 决策 6：JWT 用户隔离、向量同步与游客过期清理

- **JWT 隔离**：所有 `/api/reviews/**` 控制器从 `AuthUserPrincipal` 提取 `userId`，对 `cardIds`、`itemId` 严格校验 `Objects.equals(entity.getUserId(), userId)`，不匹配统一返回 HTTP 404（避免探测他人资源存在性）。
- **向量同步**：单卡复习完成并更新 `tutor_knowledge_points` 后，调用 `knowledgeVectorGateway.upsertPersonalPoint(point)`，确保后续辅导会话检索到的个人知识点元数据（`status`、`box`）保持最新。
- **游客过期清理**：`tutor_review_items` 与 `tutor_review_logs` 均通过 `user_id REFERENCES tutor_users(id) ON DELETE CASCADE` 关联 `tutor_users`；现有 `GuestCleanupService.cleanupSingleGuest(userId)` 删除 `tutor_users` 时会自动级联清理全部复习项与复习日志，无需额外清理脚本，且需要在 `GuestExperienceTest` 或新测试中明确验证。

### 决策 7：前端 `/review` 工作台与跨页面入口

- **路由替换**：在 `frontend/src/router/index.ts` 将 `/review` 的组件由 `PlaceholderModuleView` 替换为 `ReviewView.vue`。
- **页面结构（`ReviewView.vue`）**：
  - **看板模式**：顶部统计卡（「今日待复习数」「急需巩固」「到期」「最近完成」+ 领域/关键词筛选）；主体展示「按领域汇总」分布条、「急需巩固」卡片列表（支持多选或单卡启动）与「到期」卡片列表，以及底部折叠/轻提示区（「已到期未制卡 → 去 `/cards`」「未完成知识点 → 去 `/workspace`」）与最近复习日志列表。
  - **三阶渐进唤醒模式（`ReviewRunnerPanel.vue`）**：
    - 顶部显示当前队列进度（如「第 1 / 3 项」）、当前盒子（如 `Box 2 · 间隔 3 天`）与三阶步骤条（`一阶场景回忆 → 二阶图解误区提示 → 三阶完整背面重讲`）。
    - 一阶仅渲染正面场景题、作答框与「提交检验」「查看提示（进入第二阶）」按钮。
    - 二阶新增渲染 `MermaidDiagram.vue`（复用 `knowledge-cards` 组件，自动支持 SVG 与纯文本降级）与原误区对比，提供「借助提示提交作答」「还是想不起来（进入第三阶重讲）」按钮。
    - 三阶展示完整背面（含实时 `userWords` 与 `aiNote`）+ 因果链 3 句话带练卡片 + 复述输入框，提供「提交复述」「还是没懂，记为卡住」按钮。
    - 每完成一项立即展示结果横幅（`solid` / `rusty` / `forgotten` / `blocked`、盒子变化、最新状态、下次复习日期，若为 `blocked` 附带「前往辅导工作台重学」按钮），并提供「下一项」与「返回看板」操作。
- **已有入口联动**：
  - `CardsView.vue`：卡片详情顶部操作区新增「立即复习此卡」按钮（主知识点为 `learned`/`mastered` 时可用），点击跳转 `/review?cardId=<id>`，`/review` 读取 `cardId` 后自动调用 `POST /api/reviews/start` 进入第一阶。
  - `QuizPanel.vue` / `WorkspaceView.vue`：小测验完成区在现有「生成知识卡片」旁新增次级按钮「前往间隔复习」（跳转 `/review`），不改变原有制卡主链路。

## Risks / Trade-offs

- **[Risk] 用户在第三阶重讲后随手输入敷衍文本被 Stub 长度规则误判通过** → **Mitigation**：正式模式由 LLM 对照 `causalChain` 严格判分（拿不准判低）；离线 Stub 模式下除长度门槛外结合简单关键词/非重复字符检查，并在前端提供显式「还是没懂，记为卡住」按钮确保测试与真实用户均可准确落入 `blocked`。
- **[Risk] 同一张卡片被多标签页并发提交导致重复升盒或重复记日志** → **Mitigation**：`submit` 与 `mark-blocked` 在事务内对 `tutor_review_items` 执行条件更新（仅当 `status = 'active'` 才可转为 `completed`，若影响行数为 0 则抛出 HTTP 400 拒绝重复提交），保证幂等与状态一致性。
- **[Risk] 既有 PostgreSQL 实例已存在 `tutor_review_logs` 表，直接 `CREATE TABLE IF NOT EXISTS` 不会追加新列** → **Mitigation**：在 `schema.sql` 中紧随建表语句后使用 PostgreSQL 原生幂等语句 `ALTER TABLE tutor_review_logs ADD COLUMN IF NOT EXISTS ...`，新旧环境均可安全重复执行。
- **[Risk] 多领域知识点在「按领域汇总」中跨多个领域出现，用户可能误解总待复习数** → **Mitigation**：接口明确区分去重的 `dueTodayCount` 与分领域计数的 `byDomain`，前端在「按领域汇总」卡片副标题注明「同一卡片涉及多个领域时会在对应领域分别计入」。

## Migration Plan

1. 在 `backend/src/main/resources/db/schema.sql` 中同步在 `CREATE TABLE IF NOT EXISTS tutor_review_logs` 内声明新增可空列，并在表后追加不含重复外键约束的幂等 `ALTER TABLE tutor_review_logs ADD COLUMN IF NOT EXISTS ...` 语句以及 `tutor_review_items` 建表与索引语句；既保证 H2 `MODE=PostgreSQL` 测试库一次建表成功，也保证既有 PostgreSQL 实例平滑升级，兼容所有历史 `via='session'` 日志。
2. 如需回滚，因 `tutor_review_logs` 新增列均可空、`tutor_review_items` 为独立新表，旧版代码可继续读写原字段而不受破坏。
