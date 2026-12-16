# Tasks：辅导会话（四阶段苏格拉底式学习与双路向量检索）

## 1. Spring AI、PgVector 配置与会话持久层

- [x] 1.1 在 `backend/pom.xml` 引入 Spring AI BOM、DeepSeek/OpenAI 兼容模型与 PgVector VectorStore 依赖，在 `application.yml` 与 `application-test.yml` 配置模型/向量开关与占位符（不写入任何真实密钥），并新增 `backend/src/main/resources/db/pgvector-init.sql` 定义 `vector.tutor_vector_store` 建表 DDL（不含 `CREATE SCHEMA`）；验证：在 `backend` 目录执行 `mvn test-compile` 编译通过，且 `git diff` 不含真实密钥
- [x] 1.2 新增 `TutorStudySession`、`TutorSessionMessage`、`TutorReviewLog` 实体与对应 MyBatis-Plus Mapper（复用 `schema.sql` 既有表结构与 `JsonbStringTypeHandler`）；验证：编写并运行持久层测试，确认会话、消息、复习日志 CRUD 及 JSONB 上下文读写在 H2 测试库通过

## 2. 5 篇原创 CS 公共教材与双路向量检索

- [x] 2.1 在 `backend/src/main/resources/kb/` 编写 5 篇项目原创 CS 原理教材（`01-copy-on-write.md`、`02-virtual-memory-page-table.md`、`03-tcp-time-wait.md`、`04-bplus-tree-index-lookup.md`、`05-isolation-gap-lock-phantom-read.md`），每篇覆盖核心因果链、常见误区与识别信号并在文末注明公开一手出处（不粘贴原文）；验证：检查 5 篇文件均存在、结构完整、文末含出处且每篇能清晰回答对应原理因果链
- [x] 2.2 实现 `KnowledgeVectorGateway` 抽象、生产环境 `PgVectorKnowledgeGateway`（按 `source_type = public_kb` 与 `source_type = personal_point + user_id` 过滤，支持个人知识点确定性 ID 覆盖更新、按 `userId` 删除，以及用户未向量化知识点的首次检索按需同步与关键词回退、不阻塞 `POST /api/auth/guest`）及离线测试环境 `InMemoryKnowledgeVectorGateway`，并实现 `PublicKbIngestionRunner` 幂等切块入库；验证：编写并运行 `mvn test -Dtest=KnowledgeRetrievalTest`，验证 5 篇教材重复入库幂等、`public_kb` 命中核心因果链、`personal_point` 跨用户严格隔离、更新不产生重复副本以及按需同步与回退行为
- [x] 2.3 在 `GuestCleanupService#onUserDeleted(Long userId)` 中接入 `KnowledgeVectorGateway.deleteByUserId(userId)` 清理过期游客的 `personal_point` 向量；验证：扩展 `GuestExperienceTest` 运行 `mvn test -Dtest=GuestExperienceTest`，确认清理过期游客 G1 时同步清除 G1 的个人向量且不影响 G2、正式用户及 `public_kb` 向量

## 3. 个人知识基线上下文注入与大模型网关

- [x] 3.1 实现 `TutorContextAssembler` 与 Spring AI `TutorContextAdvisor`，按当前用户组装 6 领域档位（未定级按全 `L0`、跨领域取最低档位）、默认已知词（扣除反选未知词）、已学/未知知识点、熟悉语言、讲解方式偏好、禁用词替换规则、防高估边界与 `public_kb` 检索片段；验证：编写并运行 `TutorContextAssemblerTest`，验证已定级用户、未定级用户与含禁用词/边界/反选词用户的上下文拼装结果完全符合规则
- [x] 3.2 定义 `TutorLlmGateway` 接口及结构化输出 Record（卡点诊断菜单、迁移题与内部必答要点、小测验判分结果），实现基于 Spring AI `ChatClient` 的 DeepSeek SSE 流式讲解与结构化输出网关（挂载 `TutorContextAdvisor`），并提供测试环境可编程 Stub；验证：编写并运行 `mvn test -Dtest=TutorLlmGatewayTest`，确认流式分片、结构化输出校验与解析异常保护均通过

## 4. Java 确定性四阶段状态机与辅导会话服务

- [x] 4.1 实现 `TutoringStateMachine` 与 `SessionContextData`，严格约束 `flashback` / `diagnose` / `explain` / `quiz` 合法跃迁及掌握度判定规则（盒子 `>= 4` 不完整闪回；当场答对上限 `learned`；隔天及以后不靠提示独立答对升级 `mastered` 并记 `tutor_review_logs`；用户原话原样写入 `user_words`；小测验前搁置记 `parked + breakpoint`；前置断层熔断记 `blocked + stuckReason + blockedBy`）；验证：编写并运行 `TutoringStateMachineTest`，覆盖全部合法跃迁、非法阶段拒绝、闪回边界、隔天升级与原话保真断言
- [x] 4.2 实现 `TutoringSessionService`，打通会话列表与未完成知识点查询、创建会话（个人检索 + 闪回判定/卡点菜单）、闪回决策、卡点确认与相似知识点去重绑定、SSE 流式分步讲解与消息落库、小测验出题与结构化判分落库、搁置断点、前置熔断及从 `in_progress`/`parked`/`blocked` 恢复续学；验证：编写并运行 `TutoringSessionServiceTest`，覆盖去重二次确认、流式消息持久化、刷新还原上下文与从搁置断点恢复

## 5. 辅导会话 REST & SSE 控制器与集成测试

- [x] 5.1 实现 `TutoringSessionController` 及全部请求/响应 DTO，暴露 `/api/sessions`、`/api/sessions/{id}`、`/api/sessions/resume/{pointId}`、`/flashback`、`/checkpoint`、`/explain/stream`（`text/event-stream`）、`/quiz/start`、`/quiz/submit`、`/park`、`/block` 接口，强制按 JWT `userId` 校验会话与知识点归属；验证：编写并运行 `TutoringSessionControllerTest`（MockMvc），覆盖未登录 401、跨用户访问拒绝、四阶段完整闭环、SSE 流式事件帧与持久化、小测验判分落库与游客过期清理

## 6. 前端辅导工作台（`/workspace`）

- [x] 6.1 新增 `frontend/src/types/session.ts` 与 `frontend/src/api/session.ts`，封装全部 `/api/sessions/**` REST 调用与基于 `fetch` + `ReadableStream` 的 SSE 流式读取客户端（自动附加 `Authorization: Bearer` 并在 401 时复用登出跳转）；验证：在 `frontend` 目录执行 `npm run type-check` 通过
- [x] 6.2 实现 `frontend/src/views/WorkspaceView.vue` 及阶段交互子组件（左侧历史会话与 `in_progress`/`parked`/`blocked` 未完成知识点栏、顶部四阶段进度条与知识点状态徽章、闪回对比卡片与「想起来了/忘了重新学」操作、多选卡点菜单与相似知识点去重确认弹窗、SSE 逐字流式讲解消息流与快捷操作「继续」「没懂」「换个说法」「先到这」「前置知识太深先卡住」「进入小测验」、小测验作答与结构化判分反馈卡片），并在 `frontend/src/router/index.ts` 将 `/workspace` 替换指向 `WorkspaceView.vue`；验证：执行 `npm run type-check && npm run build` 无报错

## 7. 综合验收

- [x] 7.1 在 `backend` 运行全量测试 `mvn test`，在 `frontend` 运行 `npm run type-check && npm run build`，并核对所有修改文件中无任何硬编码真实 API Key 或数据库密码；验证：后端全部测试绿色通过、前端类型检查与生产构建成功、仓库无敏感信息泄露
