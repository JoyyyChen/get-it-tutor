# Proposal：辅导会话（四阶段苏格拉底式学习与双路向量检索）

## Why

系统已完成账号与一键游客体验（第 1 次变更）以及 6 领域知识基线与个人表达规则定级（第 2 次变更），但主工作台 `/workspace` 目前仍为占位页，尚未提供真正的苏格拉底式辅导闭环。作为第一阶段六次变更中的第 3 次，本次变更引入 Spring AI（DeepSeek + DashScope Embedding + PgVector）、确定性 Java 四阶段教学状态机与前端辅导工作台，将个人知识基线转化为「先诊断卡点、再按档位分步拆解、最后迁移检验落库」的核心学习体验。

## What Changes

- **接入 Spring AI 与双路 PgVector 检索能力**：
  - 引入 Spring AI 依赖与配置，聊天与分步讲解使用 DeepSeek（SSE 流式输出），小测验判分与诊断卡片提取使用结构化输出（Structured Output），向量化统一使用 DashScope 在线 API（`text-embedding-v3`）。
  - 复用 PostgreSQL `vector` schema 下的 PgVector 向量表（不依赖 `CREATE SCHEMA` 权限），按 `metadata` 区分 `personal_point`（按 `userId` 严格隔离，用于记忆闪回与知识点去重）与 `public_kb`（全局只读）。
  - 编写 5 篇项目原创 CS 原理说明作为 `public_kb` 公共教材（写时复制、虚拟内存与页表、TCP TIME_WAIT、B+ 树索引与回表、隔离级别与间隙锁/幻读），依据公开一手资料撰写并在文末注明出处，启动时幂等切块入库。
- **实现 Java 确定性四阶段教学状态机与上下文注入**：
  - 四阶段严格按 `flashback`（记忆闪回）→ `diagnose`（选择卡点）→ `explain`（分步拆解）→ `quiz`（迁移小测验）流转；教学阶段与知识点掌握状态（`unknown` / `in_progress` / `learned` / `mastered` / `parked` / `blocked`）只由界面操作与 Java 状态机写入，模型仅负责诊断、拆解、出题和判分。
  - 在每次讲解与诊断前，通过定制上下文拼装 / Advisor 注入当前用户的 6 领域档位、已知词、未知词、熟悉语言、讲解方式偏好、禁用词替换规则与防高估边界（未定级用户按全 `L0` 兜底讲解并在结束时温和提醒定级）。
  - 实现记忆闪回规则：命中高度相似的个人旧知识点且满足闪回条件（盒子 `< 4` 且距上次学会/复习满 3 天）时展示卡点、关键材料、用户原话与 AI 补充，让用户选择「想起来了」或「忘了，重新学」；盒子达到第 4 盒后不再完整闪回；不满足完整闪回时仅说明与已学内容的关系。
  - 实现严格掌握度判定与异常收束：当场答对迁移题上限记为 `learned`（新学会），隔天及以后不靠提示独立答对才记为 `mastered`（已掌握）；用户复述原话原样保存至 `user_words`，AI 纠偏写入 `ai_note`；小测验前中途结束记为 `parked` 并记录断点；前置知识断层过大时触发熔断记为 `blocked` 并记录原因与所缺前置。
- **持久化对话与断点恢复**：
  - 所有会话元信息、阶段、断点与逐轮消息持久化写入 `tutor_study_sessions` 与 `tutor_session_messages`；刷新页面或从「未完成/搁置列表」重新进入时完整恢复阶段、断点与历史消息。
  - 完善 `GuestCleanupService#onUserDeleted` 扩展点，确保过期游客清理时同步删除该用户在 PgVector 中的全部 `personal_point` 向量记录。
- **替换前端 `/workspace` 占位页为完整辅导工作台**：
  - 提供左侧会话/未完成知识点列表（支持新建提问、从 `in_progress` / `parked` / `blocked` 继续学习）、顶部四阶段步骤条与当前知识点状态徽章、主对话流（支持 SSE 逐字流式渲染与代码/示意图展示）、闪回对比卡片、多选卡点菜单、分步推进与快捷操作（「没懂」「换个说法」「先到这」「进入小测验」「前置知识太深先卡住」）、迁移小测验作答与结构化判分反馈面板。

## Capabilities

### New Capabilities

- `tutoring-session`: 苏格拉底式四阶段辅导会话（记忆闪回、选择卡点、分步拆解、迁移小测验）、Java 确定性状态机、个人知识基线上下文注入、DeepSeek SSE 流式讲解与结构化判分、对话持久化与断点恢复、前端辅导工作台及游客会话隔离清理。
- `knowledge-retrieval`: 基于 PgVector（`vector` schema）与 DashScope `text-embedding-v3` 的双路向量检索能力，包含按 `userId` 隔离的个人知识点向量化/闪回检索/去重与过期游客向量清理，以及 5 篇原创 CS 公共教材的只读入库与因果链检索。

### Modified Capabilities

（无，既有 `user-auth`、`guest-experience` 与 `knowledge-baseline` 的规格行为保持不变。）

## 范围之外（不做什么）

- **不做** 知识卡片的生成、预览确认、编辑与 Mermaid 渲染（留待第 4 次变更「知识卡片」）。
- **不做** 莱特纳 6 盒间隔复习看板、每日到期调度与三阶渐进复习交互（留待第 5 次变更「间隔复习」）。
- **不做** 个人档案全景页（6 领域 ECharts 雷达图、各掌握状态计数、卡片与待复习统计，留待第 6 次变更「个人档案页」）。
- **不做** 第二阶段功能（PDF 导出、操作撤销 Undo、自动化对比评测实验）。
- **不做** 通用自主代理（ReAct 工具循环）、联网搜图或每次对话都重复写入向量库；不复用旧项目随手编写的测试笔记。
- **不做** 模型自主改写数据库中的教学阶段、掌握状态或复习盒子；所有状态跃迁必须经由 Java 确定性状态机执行。

## Impact

- **后端依赖与配置**：`backend/pom.xml` 引入 Spring AI BOM、DeepSeek/OpenAI 兼容模型 Starter 与 PgVector VectorStore Starter；`application.yml` 补充模型与 PgVector 配置（密钥通过环境变量注入，不写入仓库）；`application-test.yml` 在 H2 测试环境下采用可替换的向量与模型 Mock/Stub，确保离线单元测试与集成测试稳定通过。
- **后端新增**：5 篇原创公共教材（`backend/src/main/resources/kb/`）、教材幂等入库组件、PgVector 双路检索与 `personal_point` 同步服务、`TutorContextAdvisor` / 提示词组装服务、四阶段状态机与 `TutoringSessionService`、`TutoringSessionController`、会话/消息/复习日志实体与 Mapper、结构化输出 DTO 及单元测试/集成测试。
- **后端调整**：在 `GuestCleanupService#onUserDeleted` 接入 `personal_point` 向量清理；在游客种子数据创建时保障个人知识点检索可用（按需同步或延迟向量化，避免无外网密钥时阻塞游客登录）。
- **新增后端接口**：会话列表与未完成知识点查询、创建/恢复会话、闪回决策、卡点确认与去重绑定、SSE 流式分步讲解、进入小测验与出题、提交小测验结构化判分、搁置（`parked`）与前置熔断（`blocked`）等 `/api/sessions/**` 接口。
- **前端新增/调整**：替换 `/workspace` 路由的 `PlaceholderModuleView` 为 `WorkspaceView.vue` 及子组件，新增 `src/api/session.ts`（含 `fetch` 读取 SSE 流与鉴权处理）和 `src/types/session.ts`。
