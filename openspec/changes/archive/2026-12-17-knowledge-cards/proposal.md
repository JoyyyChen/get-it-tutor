# Proposal：知识卡片（knowledge-cards）

## Why

在第 3 次变更完成「辅导会话」后，学习者已经能通过四阶段苏格拉底式对话学懂计算机知识点并在小测验中留下原话与掌握状态，但尚缺少将「已学会」的知识点沉淀为结构化正反面复习卡片的能力，前端 `/cards` 页面也仍为占位页。本次变更旨在补齐「学完即沉淀、可随时补做」的知识卡片能力，让每个已学会知识点拥有一张正面场景题 + 背面结构化因果与 Mermaid 示意图的复习卡，同时为第 5 次变更（莱特纳间隔复习）提供稳定的卡片数据基础。

## What Changes

- **制卡资格校验与单知识点单卡约束**：仅允许状态为 `learned`（新学会）或 `mastered`（已掌握）的知识点生成或更新卡片；对 `in_progress`、`parked`、`blocked`、`unknown` 状态的知识点拒绝制卡，并返回明确引导提示（先完成小测验或等学会后再做）。同一用户下每个主知识点仅保留一张卡片，已有卡片时执行更新而不新建第二张。
- **结构化预览生成与用户确认落库**：基于 Spring AI Structured Output（离线模式由 Stub 网关兜底）为已学会知识点生成完整卡片预览（正面场景题 + 背面标准说法、因果链、关键图、误区对比、同类题信号）；支持用户一次选择多个已学会知识点时拆分为多张独立卡片预览，并互相记录关联知识点（`relatedPointIds`）。用户可在前端审阅、微调或剔除预览卡片后再点击确认保存，经 Java 端确定性校验后落库，模型不得直接改写掌握状态、复习盒子或保存标志。
- **不漂移的原话与纠偏引用**：卡片背面展示的「用户原话」与「AI 纠正」实时读取自主知识点记录的 `user_words` 与 `ai_note` 字段，不在 `tutor_review_cards.back_json` 中另存会漂移的副本。
- **Mermaid 关键图优先与纯文本降级**：关键图字段优先使用 Mermaid 语法并在前端渲染为 SVG 图示；当 Mermaid 解析失败或内容为纯文本字符图时，自动降级为等宽纯文本展示，不阻断保存与阅读。
- **复用数据表与多用户/游客严格隔离**：直接复用已有 `tutor_review_cards` 表（补充 `(user_id, primary_point_id)` 唯一索引以在数据库层兜底单知识点单卡约束），同步完善游客种子卡片的 `back_json` 结构；所有接口按当前 JWT 用户严格隔离（含可选 `sessionId` 的会话归属校验），游客卡片随过期游客账号级联清理，不影响其他游客与正式用户。
- **替换前端 `/cards` 占位页**：实现完整的知识卡片管理页，支持卡片列表检索与筛选、正反面翻转/切换阅读、从已学会知识点（按候选接口的 `hasCard` 与 `existingCardId` 区分新建或更新）发起预览与编辑确认保存，并在工作台小测验完成后提供快捷跳转制卡入口。

## 不做什么（范围之外）

- **不做**莱特纳 6 盒复习看板、每日到期调度和三阶渐进复习交互（留待第 5 次变更 `spaced-review`）。
- **不做**个人档案 6 领域雷达图和全景统计页（留待第 6 次变更 `profile-dashboard`）。
- **不做** PDF 导出、操作撤销（Undo）、卡片合并删除与对比评测实验。
- **不把**本机技能里的 Python 脚本、终端斜杠命令以及「模型自己改状态」搬进后端；模型只负责通过结构化输出生成卡片草稿，不得直接修改掌握状态、复习盒子或落库状态。

## Capabilities

### New Capabilities
- `knowledge-cards`: 知识卡片的资格校验、多卡拆分与结构化预览生成、确认保存与同知识点更新、正反面阅读（实时关联知识点原话与 AI 纠正）、Mermaid 优先与纯文本降级渲染，以及基于 JWT 的用户隔离与游客过期清理。

### Modified Capabilities
- （无现有长期规格的需求级变更；现有 `guest-experience` 与 `tutoring-session` 的既有需求保持兼容不变。）

## Impact

- **数据库**：复用 `public.tutor_review_cards` 与 `public.tutor_knowledge_points`，在 `backend/src/main/resources/db/schema.sql` 中为 `tutor_review_cards` 增加 `(user_id, primary_point_id)` 唯一索引，不新增业务表。
- **后端**：新增 `CardController`、`CardService`、`CardBackContent` 及卡片请求/响应 DTO；在 `TutorLlmGateway`、`SpringAiTutorLlmGateway`、`StubTutorLlmGateway`、`StructuredOutputValidator` 中扩展结构化制卡预览方法与确定性校验；同步完善 `GuestSeedDataFactory` 预置卡片的 `back_json` 字段（兼容旧结构读取）。
- **前端**：安装 `mermaid` 依赖；新增 `frontend/src/api/card.ts`、`frontend/src/types/card.ts`、`frontend/src/views/CardsView.vue`、`frontend/src/components/cards/MermaidDiagram.vue`、`frontend/src/components/cards/CardPreviewDrawer.vue` 等组件；在 `frontend/src/router/index.ts` 将 `/cards` 路由从 `PlaceholderModuleView` 替换为 `CardsView`，并在 `QuizPanel.vue` 测验通过后提供跳转 `/cards` 制卡的快捷入口。
- **测试**：新增后端离线单元与集成测试（制卡资格校验、结构化输出校验、多卡拆分与互相关联、同知识点更新、原话实时读取、跨用户拒绝与游客过期清理）及前端类型检查与构建验证。
