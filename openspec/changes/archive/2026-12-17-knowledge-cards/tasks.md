# Tasks：知识卡片（knowledge-cards）

## 1. 数据表约束、卡片背面模型与游客种子对齐

- [x] 1.1 在 `backend/src/main/resources/db/schema.sql` 中为 `tutor_review_cards` 增加幂等唯一索引 `uk_tutor_cards_user_primary_point (user_id, primary_point_id)`，并在后端新增 `CardBackContent` 模型与兼容解析工具（仅序列化 `standard`、`causalChain`、`diagram`、`misconception`、`reality`、`signals`，严禁写入 `userWords`/`aiNote`，且兼容读取缺少 `standard`/`reality` 的旧版种子 JSON：缺省按空串读，确认更新时须补全 `standard`）。验证：编写并运行 `mvn -f backend/pom.xml test -Dtest=CardBackContentTest`，确认序列化不含 `userWords`/`aiNote` 且旧格式可无错反序列化为空串。
- [x] 1.2 更新 `GuestSeedDataFactory.buildSeedReviewCards`，为 3 张预置游客卡片补齐完整的 `standard`、`causalChain`、`diagram`（Mermaid）、`misconception`、`reality` 与 `signals` 字段，并保持原话/纠偏仅存于 `tutor_knowledge_points`。验证：运行 `mvn -f backend/pom.xml test -Dtest=GuestExperienceTest`，确认游客初始化生成的 3 张种子卡片字段完整且 `back_json` 无副本漂移。

## 2. 结构化制卡网关与离线 Stub 支持

- [x] 2.1 在 `TutorLlmGateway` 新增 `CardDraftRequest`、`CardDraftResult` 与 `generateCardDraft(...)` 方法，并在 `StructuredOutputValidator` 中新增 `validateCardDraft(...)` 确定性校验（校验 `title`、`front`、`standard` 非空及 `causalChain` 至少包含 1 条有效步骤，缺失时抛出 HTTP 502；`diagram`/`misconception`/`reality`/`signals` 可为空但 MUST 保留字段）。验证：在 `TutorLlmGatewayTest` 补充 `validateCardDraft` 正常与残缺输出单测，运行 `mvn -f backend/pom.xml test -Dtest=TutorLlmGatewayTest` 通过。
- [x] 2.2 在 `SpringAiTutorLlmGateway` 实现基于 DeepSeek Structured Output 与 `TutorContextAdvisor` 的 `generateCardDraft(...)`（引导优先输出合法 Mermaid 关键图，且严禁在提示或结构中返回掌握状态/盒子修改指令），并在 `StubTutorLlmGateway` 实现可注入结果的确定性离线制卡草稿逻辑。验证：在 `TutorLlmGatewayTest` 补充 Stub 正常生成与 `throwParseError` 异常单测，运行 `mvn -f backend/pom.xml test -Dtest=TutorLlmGatewayTest` 通过。

## 3. 知识卡片服务层与 REST 接口

- [x] 3.1 新增卡片 DTO（`CardRequests`、`CardResponses`）与 `CardService`，实现：
  - `listCandidates(userId)`：返回全部知识点、`eligible`（仅 `learned`/`mastered` 为 `true`）、`ineligibleReason` 及 `hasCard`/`existingCardId`；
  - `previewCards(userId, request)`：校验可选 `sessionId` 归属当前用户（不存在或跨用户 404，不读取其消息且不调用模型）、`pointIds` 数量 1~5（为空或超限 400，不调用模型）、知识点归属与 `learned`/`mastered` 资格（`in_progress`/`parked`/`blocked`/`unknown` 抛 HTTP 400 并提示先完成小测验或等学会后再做卡）；支持单卡与多知识点多卡拆分预览并自动互填 `relatedPointIds`，实时投影 `userWords` 与 `aiNote`，不落库且不修改知识点状态/盒子；
  - `confirmSaveCards(userId, request)`：事务内二次执行资格、归属、去重与必填校验，按 `(userId, primaryPointId)` 执行原地更新（保留原 `id` 与 `createdAt`）或新建，绝不修改 `status` 与 `box`；
  - `listCards(userId, keyword, domain)` 与 `getCardDetail(userId, cardId)`：按 `userId` 过滤并实时关联查询主知识点的 `userWords`、`aiNote` 与关联知识点摘要。
  验证：新增 `CardServiceTest` 离线测试覆盖资格拒绝、单卡预览不落库、多卡拆分互相关联、同知识点更新不建第二张、知识点更新 `userWords`/`aiNote` 后卡片实时反映、以及不改动 `status`/`box`，运行 `mvn -f backend/pom.xml test -Dtest=CardServiceTest` 通过。
- [x] 3.2 新增 `CardController`，暴露 `GET /api/cards`、`GET /api/cards/{cardId}`、`GET /api/cards/candidates`、`POST /api/cards/preview`、`POST /api/cards/confirm` 接口，全部沿用 controller 的 `requireUserId()` 私有辅助（基于 `UserContext.getUserId()`，未登录返回 401）做 JWT 用户隔离。验证：新增 `CardControllerTest`（MockMvc 离线集成测试）验证完整预览-编辑-确认保存-列表-详情闭环、未登录 401、未学会知识点 400、`pointIds` 为空/超过 5 个 400、跨用户读取/预览/确认保存/冒用他人 `relatedPointIds` 均返回 HTTP 404 或 403，以及传入他人 `sessionId` 返回 404，运行 `mvn -f backend/pom.xml test -Dtest=CardControllerTest` 通过。
- [x] 3.3 在 `GuestExperienceTest` 中补充游客卡片隔离与过期清理集成测试：游客 A 确认保存新卡并更新预置卡后，验证游客 B 跨用户访问被拒绝；将游客 A 标记过期并触发 `GuestCleanupService.cleanupExpiredGuests()`，验证游客 A 的全部 `tutor_review_cards` 记录随账号彻底删除，而未过期游客 B 与正式用户的卡片完好无损。验证：运行 `mvn -f backend/pom.xml test -Dtest=GuestExperienceTest` 全部通过。

## 4. 前端 Mermaid 降级组件与 `/cards` 页面

- [x] 4.1 在 `frontend` 安装 `mermaid` 依赖并封装 `frontend/src/components/cards/MermaidDiagram.vue`：优先通过 `mermaid.render()`（`securityLevel: 'strict'`）渲染 SVG，解析失败或纯文本时捕获异常自动降级为等宽 `<pre>` 纯文本块并展示温和提示，支持「渲染图 / 源码」切换且绝不阻断外部保存与阅读。验证：运行 `npm --prefix frontend run type-check` 通过。
- [x] 4.2 新增 `frontend/src/types/card.ts` 与 `frontend/src/api/card.ts`，封装 `/api/cards`、`/api/cards/{cardId}`、`/api/cards/candidates`、`/api/cards/preview`、`/api/cards/confirm` 接口调用与类型定义。验证：运行 `npm --prefix frontend run type-check` 通过。
- [x] 4.3 实现 `frontend/src/components/cards/CardPreviewDrawer.vue`（支持从候选知识点勾选 1~5 个 `learned`/`mastered` 知识点发起单卡或多卡拆分预览、灰显不可制卡状态并展示引导提示、逐张预览与编辑正反面字段、实时查看 Mermaid/纯文本降级效果、删减草稿卡后点击确认保存）与 `frontend/src/views/CardsView.vue`（卡片列表检索与领域筛选、正反面切换/翻转阅读、背面完整展示实时用户原话与 AI 纠正、标准说法、因果链、Mermaid/纯文本关键图、误区对比、同类题信号及关联知识点标签；点击已有卡片的关联知识点标签定位到该卡片，无卡时仅展示标签与摘要、不跳转），并在 `frontend/src/router/index.ts` 将 `/cards` 占位页替换为 `CardsView`。验证：运行 `npm --prefix frontend run type-check && npm --prefix frontend run build` 零错误通过。
- [x] 4.4 在 `frontend/src/components/workspace/QuizPanel.vue` 小测验完成态新增「生成知识卡片」快捷按钮并通过事件通知 `WorkspaceView.vue`，由 `WorkspaceView.vue` 负责携带 `pointId` 与 `sessionId` 跳转至 `/cards?pointId=...&sessionId=...`（不在 `WorkspaceView.vue` 重复放置按钮），`CardsView` 读取 query 自动打开预览抽屉预选该知识点。验证：运行 `npm --prefix frontend run type-check && npm --prefix frontend run build` 零错误通过。

## 5. 全量离线回归与端到端核验

- [x] 5.1 运行后端全量离线测试套件 `mvn -f backend/pom.xml test`，确认本次新增的 `CardBackContentTest`、`CardServiceTest`、`CardControllerTest`、`TutorLlmGatewayTest`、`GuestExperienceTest` 以及既有全部测试零失败。
- [x] 5.2 运行前端全量检查 `npm --prefix frontend run type-check && npm --prefix frontend run build`，并在本地启动前后端使用一键游客账号冒烟验证：查看 3 张预置卡片正反面（含 Mermaid 渲染）、在预览中输入非法 Mermaid 文本验证纯文本降级且可正常确认保存、对已有卡知识点更新确认不新增第二张、以及从 `parked`/`blocked` 知识点不可制卡并展示提示。
