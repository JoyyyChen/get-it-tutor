# get-it-tutor — Agent 指南

截至 2026-12-19，仓库已归档 8 次 OpenSpec 变更：2026-12-17 的第一阶段 MVP 六次，以及 2026-12-19 的学习者 Markdown 阅读渲染、悬停主框架导航。当前没有 active change。`openspec/specs/` 现有 10 份规格。
长期行为以 `openspec/specs/` 和代码为准；历史决策看 `openspec/changes/archive/`。
后续阶段的范围尚未定义；开始新需求前先向用户确认边界。

## 必读

- `openspec/config.yaml` — 技术栈、产品边界、proposal/specs/tasks 规则（规范以它为准，不在这里重复）
- `openspec/specs/<domain>/spec.md` — 当前有效的行为规格（10 份：`user-auth`、`guest-experience`、`knowledge-baseline`、`tutoring-session`、`knowledge-retrieval`、`knowledge-cards`、`spaced-review`、`profile-dashboard`、`learner-markdown`、`app-shell`）
- `openspec/changes/archive/` — 8 个已归档变更的 proposal / design / tasks
- `.agents/skills/openspec*/SKILL.md` — OpenSpec 各阶段流程，执行前加载对应 skill
- `openspec/decisions.md` — 当前没有未归档决定，只剩来源说明

## 常用命令（从仓库根目录执行）

| 目的 | 命令 |
|---|---|
| 后端全量测试 | `mvn -f backend/pom.xml test` |
| 后端单个测试类 | `mvn -f backend/pom.xml test -Dtest=ClassName` |
| 前端类型检查 | `npm --prefix frontend run type-check` |
| 前端生产构建 | `npm --prefix frontend run build` |
| Markdown 渲染断言 | `node --experimental-strip-types frontend/scripts/check-learner-markdown.mts` |
| 游客剩余整小时断言 | `node --experimental-strip-types frontend/scripts/check-guest-remain-label.ts` |
| 规格校验 | `openspec validate --specs --json` |
| 变更 / 任务状态 | `openspec list --json` / `openspec status --change <name>` |

- 后端测试使用 `@ActiveProfiles("test")`：H2（PostgreSQL 模式）+ `StubTutorLlmGateway` + `InMemoryKnowledgeVectorGateway`，不访问外网。当前仓库有 22 个测试类、106 个 `@Test` 方法。2026-12-20 运行 `mvn -f backend/pom.xml test` 的结果是 Tests run: 106, Failures: 0, Errors: 0, Skipped: 0。
- 这些测试**不覆盖**真实 PostgreSQL / PgVector / DeepSeek / DashScope；别把单测通过写成“已联调”。
- 前端没有自动化测试或 lint；`type-check` / `build` 通过不等于交互已验证，UI 改动要浏览器冒烟。

## 架构速览

- 后端：Java 21 / Spring Boot 3.5；controller → service → MyBatis-Plus mapper / entity。
  - `ai/`：`TutorLlmGateway` 双实现、`StructuredOutputValidator` 确定性校验、`TutorContextAssembler` / `TutorContextAdvisor`
  - `session/TutoringStateMachine`：flashback → diagnose → explain → quiz；`review/ReviewStateMachine`：Leitner 6 盒（1/3/7/16/35/90 天）
  - `security/JwtAuthFilter` + `UserContext` 是自建 JWT 认证；`spring-security-crypto` 只用于 BCrypt
  - `vector/` 知识检索；`common/` 的 `ApiResponse` 与 `GlobalExceptionHandler`
- 前端：Vue 3 + Vite + Pinia + Element Plus + Tailwind；阅读渲染用 markdown-it + DOMPurify；`views/` 页面、`components/`、`api/*.ts`、`types/`、`stores/auth.ts`、`router/`。
- 8 张业务表都以 `tutor_` 开头（含间隔复习的 `tutor_review_items`）；`spring.sql.init` 每次启动执行 `backend/src/main/resources/db/schema.sql` 自动建表/迁移。
  PgVector 表只由 `backend/src/main/resources/db/pgvector-init.sql` 手工初始化（vector schema 由 DBA 准备，不执行 `CREATE SCHEMA`）。
- 实现切换靠属性而不是 Spring profile：
  - `app.ai.llm-enabled=false` → `StubTutorLlmGateway`；`true` → `SpringAiTutorLlmGateway`
  - `app.vector.pgvector-enabled=false` → `InMemoryKnowledgeVectorGateway`；`true` → `PgVectorKnowledgeGateway`
  - 改接口时 Stub、生产实现和测试同步改；测试里用 Stub 的 `setNext*` / reset 方法。

## 不能破坏的约束

- **状态机是唯一状态真相**：`phase`、`status`、`box`、`nextReviewDate`、`learnedAt` 等由确定性状态机 / service 写；LLM 只负责诊断、拆解、出题、判分，不能写状态。
  `CardService` 的确认保存不得改 `status` / `box`。
- **用户隔离**：所有读写都带 `userId`；跨用户资源返回 404；调用 LLM 前先验归属。
  `JwtAuthFilter` 仅放行 `/api/health`、`/api/auth/register|login|guest`；过期游客清理按规格级联删除。
- **JSONB**：实体字段用 `String` + `JsonbStringTypeHandler` + `autoResultMap`；H2 与 PostgreSQL 的 JSONB 行为不等价。
- **卡片**：`back_json` 只存 6 个字段（`standard`、`causalChain`、`diagram`、`misconception`、`reality`、`signals`）；
  `userWords` / `aiNote` 每次从知识点实时投影，不落库，也不能被 confirm 请求覆盖。
- **错误契约**：`BusinessException(HttpStatus)` → HTTP 状态 + `ApiResponse{code,message,data}`；
  400 参数校验、404 归属/不存在、502 模型输出或调用失败、500 未知异常。不要吞异常或另造错误码。

## 前端要点

- API 统一走 `src/api/*.ts`：`http.ts` 加 Bearer、解包 `data.data`；401 由 `main.ts` 注册的 handler 清登录态并跳 `/login`。
  讲解流（SSE）是手动 `fetch` + `ReadableStream`，不经过 axios。
- 服务端是唯一真相：`phase`、`status`、`stage`、能否保存 / 解锁 / 生成卡片看接口响应，不要在前端推算。
- 入口参数：`/workspace?sessionId=…`、`/cards?pointId=…&sessionId=…`、`/review?cardId=…`。
  Workspace 和 Cards 只在 `onMounted` 读 query；Review 的 `cardId` 有 watch，但 `running` 时会忽略。
- 必须保留：卡片“预览 → 编辑 → 确认保存”、`userWords` / `aiNote` 只读、1–5 张上限、Mermaid 解析失败降级为原始文本。
- 学习者正文的阅读渲染以 `openspec/specs/learner-markdown/spec.md` 为准；主框架导航、账号区和游客说明以 `openspec/specs/app-shell/spec.md` 为准。
- 现有 `data-testid` 是冒烟验收的稳定选择器；新增交互补 stable testid，浏览器验收用 testid / role，不依赖 Element Plus 内部 class。
  主框架已有 `app-nav`、`nav-placeholder`、`guest-banner`、`dismiss-guest-banner`、`logout-btn`、`current-username`；阅读区有 `learner-markdown`、`learner-code-wrap`、`learner-code-copy`。
- 窄屏时左侧仍有 64px 主导航占位；工作台会话栏可收起，但不随窗口变窄自动收起。改布局必须实机检查小屏。
- 工作台铺满内容区、会话栏收起与展开，以 `openspec/specs/tutoring-session/spec.md` 为准。收起按钮的测试 id 是 `workspace-sidebar-toggle`。

## OpenSpec 流程

- 先加载对应的 `openspec-*` skill 并按它走；状态和说明以 `openspec list|status|instructions` 为准。
- 规划不改代码：propose 产出中文 proposal / spec / design / tasks 后停下，等用户新的确认或 apply 请求；
  范围、行为、验收有歧义先问用户。
- update 只改已有 artifacts，逐项确认；方案错了先改规划，再改代码。
- 一次只处理一个 change（当前没有 active change）。只有 tasks 全部 `[x]`、规格校验和测试通过、用户确认后才 archive；
  archive 后按用户要求提交并生成下一变更提示词。
- apply 只做 `tasks.md` 未勾选项，逐项验证后才把原行改成 `[x]`；不缩范围、不提前勾；跳过某项须用户同意。
- 改 `openspec/config.yaml`（哪怕只改一条 rule）也要先按 `openspec` skill 的要求来。

## 验收与交付（每次 apply 收尾照此）

1. 中文汇报：结论 → 改动 → 验证证据 → 手工验收步骤 → 未验证 / 风险。
2. 写实际运行过的命令和结果；没运行就写没运行，不能写“测试通过”；单测全绿不等于真实 DB / 模型已联调。
3. UI 改动：type-check、build、后端测试、规格校验 + 浏览器主链路冒烟；写清覆盖和未覆盖。
4. 涉及规格 / 接口 / 验收标准的 propose 或 update，提交给用户确认前，先安排一个**只读独立审查子代理**，
   检查规格一致性、越权 / 隔离、状态机边界和验收缺口；发现问题修完再收尾。
5. 归档前四项齐全：tasks 全 `[x]`、`openspec validate` 通过、后端测试与前端检查通过、用户已验收。
6. 不要自动 `git commit` / `push` / `amend`；只有用户明确要求才提交。提交前看 `git status` / `diff`，只包含本次范围。
