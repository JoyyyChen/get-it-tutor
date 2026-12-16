# Proposal：冷启动定级档案与个人表达规则

## Why

苏格拉底式辅导的核心前提是“只用学习者已知的内容作跳板，不越级跳步、也不把已知概念当小白重讲”。当前系统已完成账号与一键游客底座，但新注册用户的 `profileInitialized` 仍为 `false`，且 `/onboarding` 页面只是占位符。作为第一阶段六次变更中的第 2 次，本次变更将交付完整的 6 大 CS 领域定级向导、按档位累加的默认已知词表反选、禁用词与防高估边界管理，为第 3 次变更的 `TutorContextAdvisor` 动态上下文注入提供确定性的个人知识基线数据。

## What Changes

- 在后端内置 6 大计算机领域（`code`、`dsa`、`systems`、`network`、`database`、`tooling`）的 L0~L3 档位定义、问卷文案、累加式默认已知词表（`default-vocab.json`）及默认禁用词规则表（含替换词与正式术语例外）。
- 提供确定性定级与规则管理 REST API（零大模型 Token 消耗）：
  - 查询问卷元数据与默认词表（按 6 领域档位累加计算：L0 为空、L2 含 L1、L3 含 L1+L2）；
  - 查询与初始化/重设当前用户的知识基线档案（`tutor_profiles`），并将反选的“其实还不会”词同步落库为 `status = unknown` 的知识点记录（不覆盖已有非 `unknown` 记录，重设时保留原有学习记录与卡片）；
  - 单独调整单领域档位、增删禁用词规则（`{bad, good, except}`）与防高估边界。
- 统一 `GuestSeedDataFactory` 中预置游客档案的 JSON 数据格式（`scaffolds` 标准编码、按领域组织的 `uncheckedVocab`、结构化 `bannedWords`），确保游客进入 `/onboarding` 页面可直接无缝查看与微调。
- 替换前端 `/onboarding` 占位页为完整的「定级与规则」页面：
  - 未定级新用户进入 `/onboarding` 时呈现 4 步定级向导（① 6 领域 L0~L3 定级 → ② 语言与讲解偏好 → ③ 默认已知词表卡片墙反选 → ④ 防高估边界与禁用词确认），访问其他主框架页面时在顶栏显示前往定级的温和引导条；
  - 已定级用户（含一键游客）进入 `/onboarding` 直接展示可编辑的基线与规则配置面板，并支持点击「重新走定级向导」。

## Capabilities

### New Capabilities

- `knowledge-baseline`: 6 大 CS 领域 L0~L3 能力定级、按档位累加的默认已知词表查询与反选落库、编程语言与讲解偏好设置、结构化禁用词与防高估边界维护，以及未定级引导与游客隔离修改能力。

### Modified Capabilities

（无，既有 `user-auth` 与 `guest-experience` 的规格行为保持不变。）

## 范围之外（不做什么）

- **不做** 苏格拉底式分步辅导会话、大模型调用、SSE 流式输出与 PgVector 向量检索（留待第 3 次变更「辅导会话」）。
- **不做** 知识卡片的查看、AI 生成、编辑与 Mermaid 渲染（留待第 4 次变更「知识卡片」）。
- **不做** 莱特纳 6 盒待复习看板与三阶渐进复习交互（留待第 5 次变更「间隔复习」）。
- **不做** 个人知识档案全景页（6 领域 ECharts 雷达图、各状态知识点计数、完成率与 30 天保持率统计、知识点合并/删除，留待第 6 次变更「个人档案页」）。
- **不做** 第二阶段功能（PDF 导出、操作撤销 Undo、自动化对比评测实验）。

## Impact

- **后端新增**：`default-vocab.json` 与默认规则资源、`ProfileController`、`ProfileService`、`DefaultVocabCatalog`、对应请求/响应 DTO 及单元测试/集成测试。
- **后端调整**：更新 `GuestSeedDataFactory` 的 `tutor_profiles` 种子 JSON 结构与标准格式对齐，确保旧有 `GuestExperienceTest` 依然通过。
- **新增后端接口**：`GET /api/profile/metadata`、`POST /api/profile/vocab-preview`、`GET /api/profile/baseline`、`PUT /api/profile/baseline`、`PATCH /api/profile/tier`、`PUT /api/profile/rules`。
- **前端新增/调整**：替换 `/onboarding` 路由的占位组件为 `OnboardingView.vue`，新增 `src/api/profile.ts` 与 `src/types/profile.ts`，并在 `useAuthStore` 中同步刷新 `profileInitialized` 状态。
