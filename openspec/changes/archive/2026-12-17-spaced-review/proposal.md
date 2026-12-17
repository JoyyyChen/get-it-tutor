# Proposal：间隔复习（spaced-review）

## Why

在前四次变更完成「账号与游客体验」「定级档案」「辅导会话」与「知识卡片」后，学习者已经能将学懂的计算机知识点沉淀为结构化正反面知识卡片，但尚缺少按艾宾浩斯遗忘规律持续巩固的间隔复习闭环，前端 `/review` 页面也仍为占位页。本次变更旨在基于已保存知识卡片落地莱特纳 6 盒间隔复习看板与三阶渐进唤醒交互，帮助学习者将「新学会（`learned`）」稳步巩固为长期「已掌握（`mastered`）」，并及时拦截遗忘或前置卡壳的知识点。

## What Changes

- **莱特纳 6 盒确定性复习状态机**：以 1、3、7、16、35、90 天为 6 盒复习间隔，由 Java 确定性状态机统一计算每项复习结果（「答对 `solid`」「看了提示才想起 `rusty`」「遗忘且重讲后能复述 `forgotten`」「遗忘且重讲后仍不能复述 → `blocked` 卡住」）对应的盒子流转、掌握状态变更与下次复习日期，模型仅负责辅助判分与重讲引导，严禁越权修改掌握状态或复习盒子。
- **待复习看板与今日待复习统计**：提供复习看板查询能力，按「急需巩固」「到期」「按领域汇总」三块呈现待复习知识卡片并计算「今日待复习数」，同时附带展示「已到期但尚未制卡」与「未完成（`in_progress`/`parked`/`blocked`）」轻量提醒，支持按领域或关键词筛选与勾选/按顺序发起复习。
- **三阶渐进唤醒与即时保存**：按严格分阶段解锁执行单卡复习——第一阶只展示卡片正面场景题且服务端不返回背面内容；第二阶只解锁关键图（复用 Mermaid 优先与纯文本降级渲染）与原误区；第三阶解锁完整背面（含实时关联自知识点的用户原话与 AI 纠正）并用几句话带过因果链请用户复述。每完成一张卡片立即在同一事务内更新 `tutor_knowledge_points` 并写入 `tutor_review_logs`，防止中途退出丢失进度。
- **复用知识卡片与数据模型演进**：直接复用已有 `tutor_review_cards`、`tutor_knowledge_points`（`box`、`next_review_date`、`last_review_result`、`status`、`learned_at`、`stuck_reason` 等字段）和 `tutor_review_logs`（幂等补充审计列，不破坏旧数据），并新增轻量级 `tutor_review_items` 表承载进行中的三阶解锁状态以防跨阶泄露与刷新丢失；不重新实现任何制卡逻辑。
- **离线 Stub 完整可测与多用户/游客隔离**：在 `TutorLlmGateway` 与 `StubTutorLlmGateway` 中扩展复习作答判分与三阶因果链带练能力，离线 Stub 模式不依赖外部大模型即可跑通完整复习闭环；所有 `/api/reviews/**` 接口强制按 JWT `userId` 校验归属，独立游客账号的复习记录与进行中进度随过期清理级联彻底删除。
- **替换 `/review` 占位页并打通已有入口**：实现完整的 `/review` 间隔复习页面（复习看板 + 三阶渐进唤醒工作台），并在 `/cards` 卡片阅读页与 `/workspace` 小测验完成面板补充前往复习的合理快捷入口。

## 不做什么（范围之外）

- **不做** PDF 导出、操作撤销（Undo）和对比评测实验。
- **不做**个人档案 6 领域雷达图与学习统计全景页（留待第 6 次变更 `profile-dashboard`）。
- **不修改或重新实现** `knowledge-cards` 已有的制卡资格校验、卡片生成预览、编辑保存与正反面管理能力。
- **不把**本机技能里的 Python 脚本、终端斜杠命令以及「模型直接调脚本修改掌握状态」搬进后端。

## Capabilities

### New Capabilities
- `spaced-review`: 基于已保存知识卡片的莱特纳 6 盒间隔复习调度、待复习看板（急需巩固、到期、按领域汇总及今日待复习数）、三阶渐进唤醒接口与界面流转、Java 确定性状态机即时保存与日志记录、离线 Stub 支持，以及 JWT 用户隔离与独立游客过期清理。

### Modified Capabilities
- （无现有长期规格的需求级变更；现有 `knowledge-cards`、`tutoring-session`、`guest-experience` 的既有需求保持兼容不变，仅在前端已有页面补充不改变原有语义的复习跳转入口。）

## Impact

- **数据库**：复用 `public.tutor_knowledge_points`、`public.tutor_review_cards`、`public.tutor_review_logs`；在 `backend/src/main/resources/db/schema.sql` 中通过幂等 DDL 为 `tutor_review_logs` 扩展审计字段（`card_id`、`box_before`、`box_after`、`status_before`、`status_after`、`stage_reached`）并新增轻量级 `tutor_review_items` 表（`ON DELETE CASCADE` 关联 `tutor_users`、`tutor_knowledge_points`、`tutor_review_cards`）。
- **后端**：新增 `ReviewStateMachine`、`ReviewService`、`ReviewController`、`TutorReviewItem` 实体/Mapper 及复习请求响应 DTO；在 `TutorLlmGateway`、`SpringAiTutorLlmGateway`、`StubTutorLlmGateway`、`StructuredOutputValidator` 中扩展复习判分与三阶因果链带练输出；同步扩展 `PersonalPoint` 向量更新（复习导致状态/盒子变化时刷新个人知识点向量文档）。
- **前端**：新增 `frontend/src/api/review.ts`、`frontend/src/types/review.ts`、`frontend/src/views/ReviewView.vue` 及三阶唤醒组件；在 `frontend/src/router/index.ts` 将 `/review` 从 `PlaceholderModuleView` 替换为 `ReviewView`；在 `CardsView.vue` 与 `QuizPanel.vue`（及 `WorkspaceView.vue`）增加合理的复习跳转入口，并在 `MermaidDiagram.vue` 上直接复用关键图渲染能力。
- **测试**：新增后端单元测试与控制器/集成测试（6 盒流转状态机全分支、看板分类与今日待复习数计算、三阶严格字段裁剪与解锁顺序、即时保存与跨用户隔离、游客过期级联清理、离线 Stub 端到端闭环）以及前端类型检查与构建验证。
