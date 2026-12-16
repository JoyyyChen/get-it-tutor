# Tasks：冷启动定级档案与个人表达规则

## 1. 内置领域目录、默认词表与游客种子数据对齐

- [x] 1.1 在 `backend/src/main/resources/catalog/default-vocab.json` 置入 6 大 CS 领域（`code`、`dsa`、`systems`、`network`、`database`、`tooling`）的 L1~L3 默认已知词表，并实现 `DefaultVocabCatalog`（加载 6 领域 L0~L3 问卷文案、语言选项、3 种讲解方式 `analogy`/`diagram`/`code_trace`、默认禁用词规则列表及按档位累加的词表计算方法），编写 `DefaultVocabCatalogTest` 验证 L0 为空、L2 含 L1、L3 含 L1+L2 及非法领域/档位校验，运行 `cd backend && mvn test -Dtest=DefaultVocabCatalogTest` 全部通过。
- [x] 1.2 仅更新 `GuestSeedDataFactory.buildSeedProfile` 使游客预置档案的 `scaffoldsJson`（标准代号）、`uncheckedVocabJson`（按领域分组）与 `bannedWordsJson`（`{bad, good, except}` 规则对象列表）严格符合标准结构（不改变 `buildSeedKnowledgePoints` 的 5 条种子记录），验证 `cd backend && mvn test -Dtest=GuestExperienceTest` 全部通过。

## 2. 后端基线定级与表达规则接口

- [x] 2.1 创建定级与规则相关 DTO（`ProfileMetadataResponse`、`VocabPreviewRequest`/`Response`、`ProfileBaselineResponse`、`SaveBaselineRequest`、`UpdateTierRequest`、`UpdateRulesRequest`、`BannedWordRuleDto`）并实现 `ProfileService`：支持元数据查询、累加词表预览、基线查询（未初始化返回 `initialized: false` 与默认初值）、`@Transactional` 保存/重设基线（同步将反选词写入 `unknown` 知识点且绝不降级已有非 `unknown` 知识点或影响卡片）、单领域调档与规则独立更新。
- [x] 2.2 实现 `ProfileController`（`GET /api/profile/metadata`、`POST /api/profile/vocab-preview`、`GET /api/profile/baseline`、`PUT /api/profile/baseline`、`PATCH /api/profile/tier`、`PUT /api/profile/rules`），编写集成测试 `ProfileControllerTest` 覆盖：元数据与累加词表预览、未定级用户 `GET /api/profile/baseline` 返回 200 且 `initialized: false`、未定级用户调 `PATCH /api/profile/tier` 与 `PUT /api/profile/rules` 返回 400、非法参数 400、新用户首次定级后 `/api/auth/me` 返回 `profileInitialized: true` 且生成 `unknown` 知识点、重设基线保留既有 `mastered` 知识点与卡片并清理取消反选的 `unknown` 占位项、单领域调档与规则更新、两名游客并发修改互不干扰及过期清理后级联删除，验证 `cd backend && mvn test -Dtest=ProfileControllerTest` 全部通过。

## 3. 前端定级向导与规则配置页面

- [x] 3.1 新增 `frontend/src/types/profile.ts` 与 `frontend/src/api/profile.ts` 封装 6 个 `/api/profile/**` 接口，并在 `useAuthStore` 中提供更新 `profileInitialized` 状态的方法，验证 `cd frontend && npm run type-check` 通过。
- [x] 3.2 实现 `frontend/src/views/OnboardingView.vue` 并替换 `router/index.ts` 中 `/onboarding` 的占位组件：未定级状态展示 4 步定级向导（① 6 领域 L0~L3 卡片单选 → ② 语言与讲解方式多选 → ③ 调 `vocab-preview` 渲染默认词表卡片墙反选 → ④ 防高估边界与禁用词确认并保存）；已定级状态展示可直接编辑的 6 领域单点调档、反选词、禁用词规则表与防高估边界管理面板，支持「重新走定级向导」；在 `MainLayout.vue` 为未定级用户展示前往 `/onboarding` 的温和引导条，验证 `cd frontend && npm run type-check && npm run build` 成功。

## 4. 端到端联调验收

- [x] 4.1 运行全量后端测试 `cd backend && mvn test` 与前端构建 `cd frontend && npm run build`，并启动前后端手工走通两条验收路径：（1）新注册用户登录后看到未定级引导 → 完成 4 步定级向导并反选词项 → 刷新页面进入管理面板且状态持久化；（2）一键进入游客体验 → 打开 `/onboarding` 正确回显预置 6 领域档位、反选词、禁用词与防高估边界 → 修改单领域档位与边界并刷新确认生效，另一无痕窗口的新游客数据不受影响。

## Workflow follow-up

- 审核通过并全部勾完任务后，执行 OpenSpec 归档（`openspec-archive-change`），将 `knowledge-baseline` 规格合并进 `openspec/specs/` 并提交 Git。
