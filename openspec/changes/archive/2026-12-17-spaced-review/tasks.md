# Tasks：间隔复习（spaced-review）

## 1. 数据模型演进与持久化层

- [x] 1.1 在 `backend/src/main/resources/db/schema.sql` 中同步更新 `CREATE TABLE IF NOT EXISTS tutor_review_logs`（加入 `card_id`、`box_before`、`box_after`、`status_before`、`status_after`、`stage_reached` 可空审计列）并在表后追加不含重复外键约束的幂等 `ALTER TABLE tutor_review_logs ADD COLUMN IF NOT EXISTS` 迁移语句，同时新增 `tutor_review_items` 表及 `(user_id, status, updated_at)` 索引（外键 `ON DELETE CASCADE` 关联 `tutor_users`、`tutor_knowledge_points`、`tutor_review_cards`）。验证：运行 `cd backend && mvn test -Dtest=SessionPersistenceTest`，确认 H2 PostgreSQL 模式初始化与既有会话/日志持久化测试全部通过。
- [x] 1.2 更新 `TutorReviewLog` 实体映射新增审计列，新增 `TutorReviewItem` 实体与 `TutorReviewItemMapper`，并编写 `ReviewPersistenceTest` 验证 `tutor_review_items` 与扩展后的 `tutor_review_logs` 读写及级联删除行为。验证：运行 `cd backend && mvn test -Dtest=ReviewPersistenceTest` 全部通过。

## 2. 莱特纳 6 盒确定性状态机与 AI/Stub 扩展

- [x] 2.1 实现 `ReviewStateMachine`（固定间隔 `1/3/7/16/35/90` 天、`1 → 2 → 3` 严格解锁校验、4 类终态流转：`solid` 升盒及隔天 `learned → mastered` / 同日保持 `learned`、`rusty` 降 1 盒保底 1 盒、`forgotten` 可复述重置第 1 盒降为 `learned`、三阶重讲不能复述强制记为 `blocked` 且 `nextReviewDate = null` 并写 `stuckReason`），编写 `ReviewStateMachineTest` 覆盖全部盒子边界与状态分支。验证：运行 `cd backend && mvn test -Dtest=ReviewStateMachineTest` 全部通过。
- [x] 2.2 在 `TutorLlmGateway`、`StructuredOutputValidator`、`SpringAiTutorLlmGateway` 与 `StubTutorLlmGateway` 中扩展 `gradeReviewAnswer`（结构化判分，明确禁止修改状态或盒子）与 `generateReviewWalkthrough`（3 句话因果链重讲引导及确定性兜底），并扩展 `TutorLlmGatewayTest` 验证 Stub 离线模式确定性输出与校验器拦截异常。验证：运行 `cd backend && mvn test -Dtest=TutorLlmGatewayTest` 全部通过。

## 3. 间隔复习核心服务与 REST 接口

- [x] 3.1 新增 `ReviewRequests` 与 `ReviewResponses` DTO 及 `ReviewService` 看板与启动能力（`getReviewBoard` 区分「急需巩固」「到期」「按领域汇总」、计算 `dueTodayCount`、支持 `domain`/`keyword` 筛选并附带 `uncardedDuePoints` 与 `unfinishedPoints`；`startReview` 校验卡片归属与 `learned`/`mastered` 资格并按第一阶严格裁剪响应，复用未完成 `active` 项；`getReviewItem` 按当前阶段裁剪并实时投影知识点 `userWords`/`aiNote`）。编写 `ReviewServiceTest` 覆盖看板分类、今日待复习数计算、第一阶零背面泄露与实时原话同步。验证：运行 `cd backend && mvn test -Dtest=ReviewServiceTest` 全部通过。
- [x] 3.2 在 `ReviewService` 实现三阶解锁与即时保存能力（`unlockNextStage`、`submitReviewAnswer`、`markBlocked`、`listReviewLogs`）：事务内原子更新 `tutor_review_items`（条件更新防重复提交）、`tutor_knowledge_points`、`tutor_review_logs`（`via = 'review'`）并调用 `knowledgeVectorGateway.upsertPersonalPoint` 刷新个人向量；扩展 `ReviewServiceTest` 覆盖 `solid`、`rusty`、`forgotten`、`blocked`、答偏保持阶段与重复提交拦截。验证：运行 `cd backend && mvn test -Dtest=ReviewServiceTest` 全部通过。
- [x] 3.3 新增 `ReviewController` 暴露 `GET /api/reviews/board`、`POST /api/reviews/start`、`GET /api/reviews/items/{itemId}`、`POST /api/reviews/items/{itemId}/unlock`、`POST /api/reviews/items/{itemId}/submit`、`POST /api/reviews/items/{itemId}/mark-blocked`、`GET /api/reviews/logs`，全部强制校验 JWT `userId` 归属。编写 `ReviewControllerTest` 覆盖完整 HTTP 闭环、跨用户 404/403 拒绝与离线 Stub 端到端测试。验证：运行 `cd backend && mvn test -Dtest=ReviewControllerTest` 全部通过。
- [x] 3.4 在 `GuestExperienceTest`（或 `ReviewControllerTest`）补充独立游客账号复习隔离与 24 小时过期清理测试：验证游客 A 与游客 B 并发复习互不串数据，过期清理后游客 A 的 `tutor_review_items` 与 `tutor_review_logs` 被彻底级联删除且不影响游客 B 与正式用户。验证：运行 `cd backend && mvn test -Dtest=GuestExperienceTest,ReviewControllerTest` 全部通过。

## 4. 前端间隔复习工作台与跨页面入口

- [x] 4.1 新增 `frontend/src/types/review.ts` 与 `frontend/src/api/review.ts`，完整对齐 `/api/reviews/**` 请求与响应类型。验证：运行 `cd frontend && npm run type-check` 无类型错误。
- [x] 4.2 新增三阶渐进唤醒组件 `frontend/src/components/review/ReviewRunnerPanel.vue`（严格按 `stage = 1/2/3` 渲染对应内容，第二阶与第三阶复用 `MermaidDiagram.vue` 展示关键图并自动降级纯文本，第三阶展示完整背面、实时 `userWords`/`aiNote` 与因果链重讲引导，完成每项立即反馈结果、最新盒子、状态变化与下次复习日期，支持 `blocked` 跳转 `/workspace` 重学）。验证：运行 `cd frontend && npm run type-check` 无类型错误。
- [x] 4.3 新增 `frontend/src/views/ReviewView.vue` 并更新 `frontend/src/router/index.ts` 将 `/review` 从 `PlaceholderModuleView` 替换为 `ReviewView`：实现顶部「今日待复习数」与筛选条、「急需巩固」「到期」「按领域汇总」三块看板、多选/一键开考、最近复习日志、未制卡到期与未完成提醒，以及支持 `/review?cardId=<id>` 直达单卡复习。验证：运行 `cd frontend && npm run type-check && npm run build` 构建成功。
- [x] 4.4 在 `frontend/src/views/CardsView.vue` 卡片详情区增加「立即复习此卡」按钮（跳转 `/review?cardId=<id>`），并在 `frontend/src/components/workspace/QuizPanel.vue` 与 `frontend/src/views/WorkspaceView.vue` 小测验完成区增加「前往间隔复习」次级入口（跳转 `/review`），不改变原有制卡与小测验逻辑。验证：运行 `cd frontend && npm run type-check && npm run build` 构建成功。

## 5. 全量回归与端到端验证

- [x] 5.1 运行后端全量自动化测试（确认第 1~5 次变更无任何回归）及前端类型检查与生产构建。验证：依次运行 `cd backend && mvn test` 与 `cd frontend && npm run type-check && npm run build`，均退出码为 0。
- [x] 5.2 在离线 Stub 模式下完成端到端人工/接口验收：使用一键游客体验进入 `/review`，确认看板正确展示今日待复习数（初始为 2）与三块分区（「急需巩固」2 张预置到期卡、「到期」空态、「按领域汇总」对应 4 个领域）、完成至少一张卡片的一阶/二阶/三阶唤醒与即时保存、刷新页面确认进度与看板数量同步更新，并验证从 `/cards` 与 `/workspace` 跳转 `/review` 正常。验证：本地启动后端（`app.ai.llm-enabled=false`）与前端，逐项核对 `specs/spaced-review/spec.md` 全部验收场景通过。

## Workflow follow-up

- 待用户审阅确认本规划并明确发出实现指令后，再按 `openspec-apply-change` 逐项实施并勾选任务。
- 全部任务勾选完成后，使用 `openspec-archive-change` 归档 `spaced-review` 并从 `openspec/decisions.md` 删除「第 5 次变更：间隔复习」对应段落。
