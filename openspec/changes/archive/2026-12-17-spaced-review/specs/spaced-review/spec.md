# spaced-review Specification

## Purpose

基于已保存的知识卡片提供莱特纳 6 盒（1、3、7、16、35、90 天）间隔复习看板与三阶渐进唤醒能力，由确定性状态机负责掌握状态、盒子与下次复习日期的即时流转与记录，并严格保障多用户与独立游客账号的数据隔离及过期清理。

## ADDED Requirements

### Requirement: 待复习看板分类与今日待复习数计算
系统 MUST 提供 `GET /api/reviews/board` 接口（支持可选 `domain` 与 `keyword` 筛选参数），基于当前用户已保存知识卡片的 `learned` 与 `mastered` 知识点构建待复习看板：将 `nextReviewDate <= today`（含历史空值兜底）的卡片计入「今日待复习数」，并划分为「急需巩固」（状态为 `learned`，或 `lastReviewResult` 为 `rusty`/`forgotten`）与「到期」（其余 `mastered` 到期项）两组，同时返回「按领域汇总」统计、已到期但尚未制卡的提醒列表与未完成知识点提醒。

#### Scenario: 查询待复习看板并正确区分急需巩固、到期与按领域汇总
- **GIVEN** 当前用户拥有 4 张已保存知识卡片：C1（`learned`、到期日为昨日、领域 `database`）、C2（`mastered`、到期日为今日、`lastReviewResult = rusty`、领域 `network`）、C3（`mastered`、到期日为今日、`lastReviewResult = solid`、领域 `systems`）、C4（`mastered`、到期日为 10 天后、领域 `systems`）
- **WHEN** 客户端请求 `GET /api/reviews/board`
- **THEN** 系统返回 HTTP 200，`dueTodayCount` 为 `3`；「急需巩固」包含 C1 与 C2 且按到期日升序排列；「到期」包含 C3；C4 不计入今日待复习；「按领域汇总」准确统计各领域到期数量（`database: 1`、`network: 1`、`systems: 1`）

#### Scenario: 按领域或关键词筛选看板且隔离未制卡到期项
- **GIVEN** 当前用户存在 1 张 `network` 领域到期卡片 C2，以及 1 个 `learned` 且到期但尚未制卡的知识点 P_no_card
- **WHEN** 客户端请求 `GET /api/reviews/board?domain=network`
- **THEN** 系统返回 HTTP 200，可复习队列仅返回匹配 `network` 领域的已制卡到期项 C2，同时在 `uncardedDuePoints` 提醒列表中展示尚未制卡的 P_no_card 以便引导去 `/cards` 制卡，不将无卡知识点混入卡片复习队列

### Requirement: 基于已保存知识卡片启动复习与第一阶严格防泄露
系统 MUST 提供 `POST /api/reviews/start`（接收 1～20 个属于当前用户的 `cardIds`）与 `GET /api/reviews/items/{itemId}` 接口创建或恢复单卡三阶复习项。系统仅允许主知识点为 `learned` 或 `mastered` 且已保存知识卡片的记录发起复习；首次启动创建 `stage = 1` 的复习项，已有未完成项时直接恢复其当前阶段；处于第一阶（`stage = 1`）时，接口响应 MUST 仅返回卡片正面场景题（`front`）、标题、主知识点元信息与当前盒子，严禁下发背面任何字段。

#### Scenario: 启动复习后第一阶仅返回正面场景题且不泄露背面
- **GIVEN** 当前用户拥有已保存知识卡片 C1（主知识点状态为 `learned`，含完整背面内容且暂无进行中复习项）
- **WHEN** 客户端向 `POST /api/reviews/start` 提交 `{"cardIds": [C1.id]}`
- **THEN** 系统返回 HTTP 200 与新建复习项列表，首项 `stage` 为 `1`，响应包含 `front` 场景题、标题、主知识点名称、领域与当前 `box`，且背面相关字段（`stage2Hint`、`fullBack`、`walkthrough`）均为 `null`

#### Scenario: 已有进行中复习项再次启动时恢复原阶段
- **GIVEN** 当前用户对卡片 C1 已存在处于 `stage = 2` 的未完成复习项 R1
- **WHEN** 客户端再次向 `POST /api/reviews/start` 提交 `{"cardIds": [C1.id]}`
- **THEN** 系统返回 HTTP 200 并直接返回原复习项 R1（`stage` 仍为 `2`、`stage2Hint` 可见、`fullBack` 仍为 `null`），不新建重复复习项也不重置进度

#### Scenario: 非法数量、未学会知识点或不存在的卡片发起复习被拒绝
- **GIVEN** 当前用户名下存在 `status = blocked` 的知识点，且存在不存在的 `cardId`
- **WHEN** 客户端向 `POST /api/reviews/start` 提交空 `cardIds`、超过 20 个 `cardIds`、不存在的 `cardId` 或主知识点处于 `blocked`/`parked` 的卡片
- **THEN** `cardIds` 为空或超过 20 个、或主知识点状态不允许复习时返回 HTTP 400 并给出明确原因提示；卡片不存在时返回 HTTP 404；上述情况均不创建复习项

#### Scenario: 从卡片阅读页对未到期卡片主动发起提前巩固复习
- **GIVEN** 当前用户拥有 `mastered` 且 `nextReviewDate` 为 10 天后的已保存卡片 C4
- **WHEN** 客户端向 `POST /api/reviews/start` 提交 `{"cardIds": [C4.id]}`
- **THEN** 系统返回 HTTP 200 并正常创建第一阶复习项，支持用户随时主动巩固复习

### Requirement: 三阶渐进唤醒逐阶解锁与完整背面实时联动
系统 MUST 提供 `POST /api/reviews/items/{itemId}/unlock` 接口严格按 `1 → 2 → 3` 顺序推进单卡唤醒阶段：解锁至第二阶（`stage = 2`）时 MUST 仅额外返回关键图（`diagram`）与原误区（`misconception`，若卡片未填则兜底返回主知识点 `stickingPoint`），仍不返回完整背面；解锁至第三阶（`stage = 3`）时 MUST 返回完整背面（其中 `userWords` 与 `aiNote` 实时读取自主知识点最新记录）以及用几句话带过因果链的重讲引导（`walkthrough`），并请用户复述。

#### Scenario: 从第一阶解锁至第二阶仅展示关键图与原误区
- **GIVEN** 复习项 R1 当前处于 `stage = 1`
- **WHEN** 客户端调用 `POST /api/reviews/items/{R1.id}/unlock`
- **THEN** 系统返回 HTTP 200，R1 的 `stage` 更新为 `2`，响应新增 `stage2Hint`（仅含 `diagram` 与 `misconception`），`fullBack` 与 `walkthrough` 仍为 `null`

#### Scenario: 从第二阶解锁至第三阶展示完整背面、实时原话与因果链引导
- **GIVEN** 复习项 R1 当前处于 `stage = 2`，主知识点 P1 的 `userWords` 与 `aiNote` 已在库中更新
- **WHEN** 客户端调用 `POST /api/reviews/items/{R1.id}/unlock`
- **THEN** 系统返回 HTTP 200，R1 的 `stage` 更新为 `3`，响应返回 `fullBack`（包含 `standard`、`causalChain`、`diagram`、`misconception`、`reality`、`signals` 及实时读取自 P1 的最新 `userWords` 与 `aiNote`）与简明因果链重讲引导 `walkthrough`

#### Scenario: 非法跳阶或对已处于第三阶及已完成的复习项解锁被拒绝
- **GIVEN** 复习项 R1 已处于 `stage = 3` 或状态为 `completed`
- **WHEN** 客户端再次调用 `POST /api/reviews/items/{R1.id}/unlock`
- **THEN** 系统返回 HTTP 400 并说明当前阶段无法继续解锁，不修改复习项状态

### Requirement: 莱特纳 6 盒确定性状态机流转与每项即时保存
系统 MUST 提供 `POST /api/reviews/items/{itemId}/submit`（提交作答并判分）与 `POST /api/reviews/items/{itemId}/mark-blocked`（第三阶重讲后仍不能复述时主动标记卡住）接口。复习结果、莱特纳 6 盒（间隔 1、3、7、16、35、90 天）、掌握状态与下次复习日期 MUST 全部由确定性状态机计算并在同一数据库事务内立即更新 `tutor_knowledge_points` 与写入 `tutor_review_logs`，模型仅输出判分反馈，严禁直接修改掌握状态或盒子。

#### Scenario: 第一阶不靠提示答对记为 solid 并升盒、隔天 learned 升为 mastered
- **GIVEN** 复习项 R1 处于 `stage = 1`，关联主知识点 P1 状态为 `learned`、`box = 1`、`learnedAt` 为昨日
- **WHEN** 客户端向 `POST /api/reviews/items/{R1.id}/submit` 提交覆盖核心因果的作答且判分通过
- **THEN** 系统返回 HTTP 200，状态机判定结果为 `solid` 并立即落库：P1 的 `box` 升为 `2`、`status` 升为 `mastered`、`nextReviewDate` 更新为 `today + 3` 天、`lastReviewResult` 为 `solid`；`tutor_review_logs` 新增 1 条 `result = solid`、`via = review` 的记录；R1 标记为 `completed` 并解锁完整背面供核对

#### Scenario: 第一阶同日提前复习答对升盒但不越级为 mastered
- **GIVEN** 复习项 R2 处于 `stage = 1`，关联主知识点 P2 状态为 `learned`、`box = 1`、`learnedAt` 为今日
- **WHEN** 客户端向 `POST /api/reviews/items/{R2.id}/submit` 提交作答且判分通过
- **THEN** 系统返回 HTTP 200，P2 的 `box` 升为 `2`、`nextReviewDate` 更新为 `today + 3` 天，但 `status` 保持为 `learned`（严格遵守隔天及以后独立答对才升 `mastered` 规则）

#### Scenario: 第二阶借助提示想起记为 rusty 并降 1 盒即时保存
- **GIVEN** 复习项 R3 处于 `stage = 2`，关联主知识点 P3 状态为 `mastered`、`box = 4`
- **WHEN** 客户端向 `POST /api/reviews/items/{R3.id}/submit` 提交作答且判分通过
- **THEN** 系统返回 HTTP 200，状态机判定结果为 `rusty` 并立即落库：P3 的 `box` 降为 `3`、`status` 保持 `mastered`、`nextReviewDate` 更新为 `today + 7` 天、`lastReviewResult` 为 `rusty`；`tutor_review_logs` 新增 1 条 `result = rusty` 记录；R3 标记为 `completed` 并解锁完整背面

#### Scenario: 第三阶重讲后能复述记为 forgotten 并重置第 1 盒
- **GIVEN** 复习项 R4 处于 `stage = 3`，关联主知识点 P4 状态为 `mastered`、`box = 5`
- **WHEN** 客户端向 `POST /api/reviews/items/{R4.id}/submit` 提交复述内容且判分通过
- **THEN** 系统返回 HTTP 200，状态机判定结果为 `forgotten`（`retoldAfterWalkthrough = true`）并立即落库：P4 的 `box` 重置为 `1`、`status` 降为 `learned`、`learnedAt` 更新为 `today`、`nextReviewDate` 更新为 `today + 1` 天、`lastReviewResult` 为 `forgotten`；`tutor_review_logs` 新增 1 条 `result = forgotten` 记录；R4 标记为 `completed`

#### Scenario: 第三阶重讲后仍不能复述强制记为卡住 blocked
- **GIVEN** 复习项 R5 处于 `stage = 3`，关联主知识点 P5 状态为 `learned`、`box = 2`
- **WHEN** 客户端在第三阶提交复述仍未通过判分，或调用 `POST /api/reviews/items/{R5.id}/mark-blocked`
- **THEN** 系统返回 HTTP 200，状态机强制将 P5 的 `status` 更新为 `blocked`、`box` 重置为 `1`、`nextReviewDate` 置空（移出到期调度）、`lastReviewResult` 为 `forgotten` 并持久化 `stuckReason`；`tutor_review_logs` 新增 1 条 `result = forgotten` 且标注转为 `blocked` 的记录；R5 标记为 `completed`

#### Scenario: 第一阶或第二阶答偏时保留当前阶段并引导解锁下一阶
- **GIVEN** 复习项 R6 处于 `stage = 1`（或 `stage = 2`），用户提交的作答遗漏核心因果导致判分未通过
- **WHEN** 客户端调用 `POST /api/reviews/items/{R6.id}/submit`
- **THEN** 系统返回 HTTP 200 且 `completed: false`，响应包含答对要点、遗漏要点与温和反馈，不修改 `tutor_knowledge_points` 也不写入 `tutor_review_logs`，前端可引导用户补充作答或点击解锁进入下一阶

#### Scenario: 已完成的复习项禁止重复提交覆盖结果
- **GIVEN** 复习项 R1 的状态已为 `completed`
- **WHEN** 客户端再次向 `POST /api/reviews/items/{R1.id}/submit` 或 `POST /api/reviews/items/{R1.id}/mark-blocked` 发起提交
- **THEN** 系统返回 HTTP 400 并提示该复习项已完成，不重复修改知识点盒子或写入重复日志

#### Scenario: 提交空白作答被拒绝且不改变状态
- **GIVEN** 复习项 R1 当前处于 `active` 状态（`stage = 1/2/3` 任一阶段）
- **WHEN** 客户端向 `POST /api/reviews/items/{R1.id}/submit` 提交空字符串或纯空白字符的 `answer`
- **THEN** 系统返回 HTTP 400 并提示作答内容不能为空，不调用模型、不修改 `tutor_knowledge_points` 也不写入 `tutor_review_logs`

### Requirement: 复习日志查询与离线 Stub 完整可测性
系统 MUST 提供 `GET /api/reviews/logs` 接口按时间倒序返回当前用户的近期复习记录（含知识点名称、结果、盒子前后变化、状态前后变化与复习时间）；当系统运行在离线 Stub 模式（`app.ai.llm-enabled=false`）时，复习作答判分与第三阶因果链重讲引导 MUST 无需外部模型即可确定性返回有效结构化结果，保障完整复习流程可独立测试。

#### Scenario: 离线 Stub 模式下完成端到端三阶复习并查询日志
- **GIVEN** 后端以 `app.ai.llm-enabled=false` 启动，当前用户拥有到期知识卡片
- **WHEN** 客户端依次调用看板查询、启动复习、解锁阶段、提交作答并查询 `GET /api/reviews/logs`
- **THEN** 全流程均返回 HTTP 200 且不发起任何外部大模型网络请求，`GET /api/reviews/logs` 准确返回刚落库的复习日志及盒子与状态变化记录

### Requirement: 前端间隔复习页面与跨页面复习入口
前端 `/review` 路由 MUST 替换原有占位页并提供完整的间隔复习工作台：顶部展示今日待复习数与看板筛选；看板清晰分为「急需巩固」「到期」「按领域汇总」三块并支持一键开始全部或勾选卡片复习；进入三阶渐进唤醒工作台后严格按当前阶段仅渲染对应内容（第一阶只见正面场景题、第二阶只见 Mermaid 优先/降级纯文本关键图与原误区、第三阶见完整背面与因果链重讲引导），每完成一项立即展示新盒子、状态变化与下次复习日期。同时，`/cards` 卡片阅读页与 `/workspace` 小测验完成面板 MUST 提供合理的快捷复习入口跳转至 `/review`。

#### Scenario: 用户在 /review 页面完成看板筛选与三阶复习闭环
- **GIVEN** 已登录用户（或一键游客）进入 `/review` 页面，名下存在到期知识卡片
- **WHEN** 用户在看板查看「今日待复习数」及「急需巩固」「到期」「按领域汇总」分区，点击某张卡片开始复习，经历第一阶作答或逐阶解锁提示/重讲并提交复述
- **THEN** 页面严格按当前阶段隐藏未解锁背面内容，提交完成后即时反馈本次结果、最新盒子与下次复习日期，返回看板后该卡片立即从今日待复习队列移除且「今日待复习数」同步减少

#### Scenario: 从知识卡片阅读页与辅导工作台快捷进入间隔复习
- **GIVEN** 用户在 `/cards` 页面阅读某张已保存知识卡片，或在 `/workspace` 页面刚完成一次小测验
- **WHEN** 用户点击卡片详情页的「立即复习此卡」按钮，或点击小测验完成区的「前往间隔复习」入口
- **THEN** 页面跳转至 `/review`（携带指定 `cardId` 时自动定位并启动该卡复习），不改变原有制卡与小测验流程

### Requirement: 复习数据的 JWT 用户隔离与独立游客过期清理
系统 MUST 在所有 `/api/reviews/**` 接口中强制按当前 JWT 解析出的 `userId` 校验卡片、知识点、复习项与复习日志的归属，拒绝任何跨用户的查看、启动、解锁、提交或日志查询；独立游客账号在间隔复习中产生的所有 `tutor_review_items` 与 `tutor_review_logs` 记录以及对 `tutor_knowledge_points` 的更新均仅属于该游客，并在游客超过 24 小时过期清理任务执行时随账号彻底级联删除，绝不影响其他未过期游客或正式用户。

#### Scenario: 跨用户访问或操作他人复习项与卡片被拒绝
- **GIVEN** 游客 A 拥有已保存卡片 C_A 与进行中复习项 R_A，游客 B 持有独立的有效 JWT
- **WHEN** 游客 B 请求 `POST /api/reviews/start`（传入 `C_A.id`）、`GET /api/reviews/items/{R_A.id}`、`POST /api/reviews/items/{R_A.id}/unlock` 或 `POST /api/reviews/items/{R_A.id}/submit`
- **THEN** 系统均返回 HTTP 404 或 HTTP 403，不泄露游客 A 的任何卡片、原话或复习进度，也不修改数据库记录

#### Scenario: 过期游客清理彻底删除游客复习进度与日志且不影响他人
- **GIVEN** 过期游客 G1 名下存在进行中复习项 `tutor_review_items` 与多条 `tutor_review_logs` 记录，同时存在未过期游客 G2 与正式用户 U1 各自的复习数据
- **WHEN** 过期游客清理任务执行
- **THEN** G1 的账号、复习项与全部复习日志被彻底级联删除，而 G2 与 U1 的复习看板、进行中进度与历史复习日志均保持完好无损
