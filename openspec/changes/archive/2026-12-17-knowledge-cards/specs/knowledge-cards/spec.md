# knowledge-cards Specification

## Purpose

为已学会的计算机知识点提供结构化正反面知识卡片的预览生成、用户确认保存、同知识点更新、正反面阅读与 Mermaid 示意图渲染能力，并与知识点记录实时联动原话与纠正，严格保障多用户与独立游客账号的数据隔离与过期清理。

## ADDED Requirements

### Requirement: 制卡资格校验与候选知识点查询
系统 MUST 提供 `GET /api/cards/candidates` 接口返回当前用户名下全部知识点及其可制卡状态与已有卡片信息，并在制卡预览与确认保存时强制校验：仅允许状态为 `learned`（新学会）或 `mastered`（已掌握）的知识点制作或更新卡片；对 `in_progress`、`parked`、`blocked`、`unknown` 状态的知识点 MUST 拒绝制卡，返回 HTTP 400 并明确提示用户先完成小测验或等学会后再做卡。

#### Scenario: 查询可制卡候选知识点列表
- **GIVEN** 当前用户存在状态为 `mastered`（已有卡）、`learned`（暂无卡）以及 `parked`、`blocked` 的知识点
- **WHEN** 客户端请求 `GET /api/cards/candidates`
- **THEN** 系统返回 HTTP 200，标记 `learned` 与 `mastered` 知识点为可制卡（`eligible: true`）并附带是否已有卡片及 `existingCardId`，同时标记 `parked`、`blocked` 等未学会知识点为不可制卡（`eligible: false`）并附带原因提示

#### Scenario: 未学会知识点发起制卡预览被拒绝
- **GIVEN** 当前用户名下知识点 P1 的状态为 `in_progress`、`parked`、`blocked` 或 `unknown`
- **WHEN** 客户端向 `POST /api/cards/preview` 提交包含 P1 的制卡预览请求
- **THEN** 系统返回 HTTP 400，错误消息明确提示「该知识点尚未学会，请先完成小测验或等学会后再制作知识卡片」，且不调用模型也不写入任何卡片数据

### Requirement: 结构化卡片预览生成与多卡拆分关联
系统 MUST 提供 `POST /api/cards/preview` 接口，基于所选 `learned`/`mastered` 知识点及可选的来源会话上下文，通过结构化输出生成卡片草稿清单但不落库。请求的 `pointIds` MUST 含 1～5 个属于当前用户的 `learned`/`mastered` 知识点，可选 `sessionId` MUST 属于当前用户。每张预览卡包含正面场景题与背面完整字段（标准说法、因果链、关键图、误区对比、同类题信号，以及实时带出的用户原话与 AI 纠正）；`title`、`front`、`back.standard` MUST 非空，`back.causalChain` 至少包含 1 条非空步骤，其余背面字段可为空但 MUST 存在。请求包含多个已学会知识点时，系统 MUST 按「一个知识点一张卡」拆分为多张预览卡，并在每张卡的 `relatedPointIds` 中互相记录所选的其他知识点。

#### Scenario: 为单个已学会知识点生成完整卡片预览
- **GIVEN** 当前用户存在 `status = learned` 的知识点 P1（含 `userWords` 与 `aiNote`）
- **WHEN** 客户端向 `POST /api/cards/preview` 提交 `[P1.id]`
- **THEN** 系统返回 HTTP 200 与 1 张完整预览卡片，包含 `front` 场景题、`back`（含 `standard`、`causalChain`、`diagram`、`misconception`、`reality`、`signals`、`userWords`、`aiNote`）以及 `action`（`create` 或 `update`），此时数据库中尚不新增或修改 `tutor_review_cards` 记录，且 P1 的掌握状态与复习盒子保持不变

#### Scenario: 多个已学会知识点拆分为多张关联预览卡
- **GIVEN** 当前用户已有两个状态为 `learned` 或 `mastered` 的知识点 P_main 与 P_pre
- **WHEN** 客户端向 `POST /api/cards/preview` 提交 `[P_main.id, P_pre.id]`
- **THEN** 系统返回 HTTP 200 与 2 张独立预览卡片，P_main 卡片的 `relatedPointIds` 包含 `P_pre.id`，P_pre 卡片的 `relatedPointIds` 包含 `P_main.id`，每张卡均拥有独立完整的正面场景题与背面内容

#### Scenario: 预览生成结果缺少必要字段时返回明确错误
- **GIVEN** 结构化输出解析异常，或 `title`、`front`、`back.standard` 缺失，或 `back.causalChain` 缺少非空步骤
- **WHEN** 客户端调用 `POST /api/cards/preview`
- **THEN** 系统经服务端校验拦截后返回 HTTP 502 及明确重试提示，不返回残缺预览且不修改任何数据库记录

#### Scenario: 可选背面字段为空时仍按完整结构返回预览
- **GIVEN** 模型输出的 `title`、`front`、`back.standard` 非空且 `back.causalChain` 有非空步骤，但 `back.diagram`、`back.misconception`、`back.reality`、`back.signals` 为空
- **WHEN** 客户端调用 `POST /api/cards/preview`
- **THEN** 系统返回 HTTP 200，预览中上述可选字段仍存在（可为空），不因可选字段为空而返回 502 或拦截

#### Scenario: 预览请求的数量上限与来源会话归属校验
- **GIVEN** 当前用户存在 `learned` 知识点 P1，另一用户 A 拥有独立会话 S_A
- **WHEN** 客户端向 `POST /api/cards/preview` 提交空 `pointIds`、超过 5 个 `pointIds`，或携带 S_A 的 `sessionId`
- **THEN** `pointIds` 为空或超过 5 个时返回 HTTP 400；`sessionId` 不存在或归属于其他用户时返回 HTTP 404；上述情况均不调用模型、不写入卡片数据，且不得读取该会话消息或将其送入模型

### Requirement: 用户确认保存、同知识点更新与单卡约束
系统 MUST 提供 `POST /api/cards/confirm` 接口接收用户审阅或修改后的卡片内容，经 Java 端确定性校验后持久化至 `tutor_review_cards`：同一用户下每个 `primaryPointId` 最多保留 1 张卡片，若该知识点尚无卡片则新建，若已有卡片则更新原卡内容与 `updatedAt` 而不新建第二张；保存过程 MUST 禁止修改知识点的掌握状态（`status`）与复习盒子（`box`）。

#### Scenario: 用户确认并微调预览内容后首次保存新卡
- **GIVEN** 当前用户名下 `learned` 知识点 P1 尚无卡片，用户已审阅预览并手动修改了标题与误区对比文案
- **WHEN** 客户端向 `POST /api/cards/confirm` 提交修改后的卡片数据
- **THEN** 系统返回 HTTP 200 并返回已保存卡片详情，`tutor_review_cards` 新增 1 条记录且内容与用户确认提交一致，P1 的 `status` 与 `box` 未被改变

#### Scenario: 对已有卡片的知识点确认保存时更新原卡不新建第二张
- **GIVEN** 当前用户名下 `mastered` 知识点 P2 已有卡片 C1
- **WHEN** 客户端向 `POST /api/cards/confirm` 提交主知识点为 P2 的更新卡片内容
- **THEN** 系统返回 HTTP 200，返回卡片的 `id` 仍为 `C1.id`、`createdAt` 保持不变、`updatedAt` 更新，数据库中 P2 对应的卡片总数仍为 1

#### Scenario: 确认保存多张拆分卡片并保持关联知识点有效
- **GIVEN** 用户确认保存已学会知识点 P_main 与 P_pre 的 2 张拆分预览卡片，且二者在 `relatedPointIds` 中互相关联
- **WHEN** 客户端向 `POST /api/cards/confirm` 批量提交这 2 张卡片
- **THEN** 系统在同一事务内完成 2 张卡片的创建或更新，并持久化互相关联的 `relatedPointIds`，返回保存后的 2 张完整卡片

#### Scenario: 确认保存时未通过资格或必填校验被拒绝
- **GIVEN** 客户端绕过预览直接向 `POST /api/cards/confirm` 提交 `status = parked` 的知识点，或提交空白的 `title` / `front` / `back.standard`，或 `back.causalChain` 为空
- **WHEN** 服务端执行确定性校验
- **THEN** 系统返回 HTTP 400 并说明具体校验失败原因，整笔保存请求不落库

### Requirement: 卡片查询与原话纠偏实时联动不漂移
系统 MUST 提供 `GET /api/cards` 与 `GET /api/cards/{cardId}` 接口返回当前用户的卡片列表与单卡详情；卡片背面展示的 `userWords`（用户原话）与 `aiNote`（AI 纠正）MUST 在读取时实时关联查询 `tutor_knowledge_points` 对应主知识点记录，不在 `tutor_review_cards.back_json` 中保存副本，确保知识点记录更新后卡片背面立即反映最新内容而不产生数据漂移。

#### Scenario: 知识点原话与 AI 纠正更新后卡片背面实时同步
- **GIVEN** 用户已为知识点 P1 创建卡片 C1，数据库中 `tutor_review_cards.back_json` 不包含 `userWords` 与 `aiNote` 字段
- **WHEN** 知识点 P1 的 `user_words` 或 `ai_note` 在后续学习中被更新，客户端再次请求 `GET /api/cards/{C1.id}` 或 `GET /api/cards`
- **THEN** 系统返回的卡片背面 `userWords` 与 `aiNote` 与知识点 P1 最新值完全一致

#### Scenario: 返回卡片列表包含主知识点与关联知识点摘要
- **GIVEN** 当前用户拥有 3 张已保存卡片，其中卡片 C1 关联了已学会知识点 P_pre
- **WHEN** 客户端请求 `GET /api/cards`（可按关键字或领域筛选）
- **THEN** 系统返回 HTTP 200 及按更新时间倒序排列的卡片列表，每张卡附带主知识点名称、掌握状态、领域标签、关联知识点列表以及完整的正反面展示数据

### Requirement: Mermaid 关键图优先渲染与纯文本降级
前端知识卡片详情与预览区域在展示背面「关键图」时 MUST 优先尝试使用 Mermaid 渲染为 SVG 图示；当关键图内容不是合法 Mermaid 语法或 Mermaid 解析失败时，页面 MUST 自动降级为等宽纯文本代码块展示，并给出温和提示，不得阻断卡片预览编辑、确认保存或正常阅读。

#### Scenario: 合法 Mermaid 关键图渲染为可视化图示
- **GIVEN** 卡片背面的 `diagram` 字段为合法的 Mermaid 语法（如 `graph LR` 或 `sequenceDiagram`）
- **WHEN** 用户在 `/cards` 页面打开卡片背面或在预览抽屉查看该卡
- **THEN** 页面将 `diagram` 渲染为清晰的 SVG 图形展示

#### Scenario: 非法 Mermaid 语法或字符图降级为纯文本且不阻断保存与阅读
- **GIVEN** 卡片背面的 `diagram` 字段包含语法错误的 Mermaid 文本或纯 ASCII 字符示意图
- **WHEN** 用户在预览中编辑该关键图并点击确认保存，或在 `/cards` 页面翻开该卡背面阅读
- **THEN** 页面捕获解析错误并自动降级以等宽纯文本块显示原图文本，不抛出未捕获前端异常，用户仍可正常确认保存与阅读卡片全部其他模块

### Requirement: 前端知识卡片页面完整交互
前端 `/cards` 路由 MUST 替换原有占位页并提供完整的知识卡片管理工作台：支持浏览当前用户的全部卡片列表、按关键词或领域筛选、打开卡片并切换/翻转查看正面场景题与背面完整内容（用户原话、AI 纠正、标准说法、因果链、关键图、误区对比、同类题信号）；关联知识点以标签展示，点击已有卡片的关联知识点标签可定位到该卡片，无卡片时仅展示标签与摘要、不跳转。并支持从已学会（`learned`/`mastered`）知识点发起单卡或多卡拆分预览、在保存前编辑或剔除草稿卡后确认保存；同时在辅导工作台小测验完成后提供快捷入口跳转至 `/cards` 为刚学会的知识点发起制卡预览。

#### Scenario: 用户在 /cards 页面阅读卡片正反面并从已学会知识点完成制卡闭环
- **GIVEN** 已登录用户进入 `/cards` 页面
- **WHEN** 用户点击已有卡片查看正面场景题并切换至背面阅读全部结构化内容；随后点击「生成/更新知识卡片」选择 1 个或多个 `learned`/`mastered` 知识点发起预览、微调文本并点击「确认保存」
- **THEN** 新保存或更新的卡片立即出现在 `/cards` 列表中且可正常翻面阅读；未学会知识点在选择器中不可发起制卡并清晰展示提示原因

### Requirement: 卡片数据的用户隔离与游客过期清理
系统 MUST 在所有 `/api/cards/**` 接口中强制按当前 JWT 解析出的 `userId` 校验卡片、知识点与可选 `sessionId` 所指向会话的归属，拒绝任何跨用户的列表、详情、预览或保存请求；独立游客账号名下的预置卡片与新增/更新卡片均仅属于该游客，在游客超过 24 小时过期清理任务执行时随账号一并彻底删除，绝不影响其他未过期游客或正式用户的卡片数据。

#### Scenario: 跨用户访问或冒用他人知识点制卡被拒绝
- **GIVEN** 用户 A（或游客 A）拥有知识点 P_A 与卡片 C_A，用户 B（或游客 B）持有独立的有效 JWT
- **WHEN** 用户 B 请求 `GET /api/cards/{C_A.id}`，或向 `POST /api/cards/preview`、`POST /api/cards/confirm` 传入 `P_A.id` 或将 `P_A.id` 放入 `relatedPointIds`，或向 `POST /api/cards/preview` 传入用户 A 的 `sessionId`
- **THEN** 系统均返回 HTTP 404 或 HTTP 403，不泄露用户 A 的任何卡片或知识点内容，也不修改数据库记录

#### Scenario: 游客过期清理彻底删除游客卡片且不影响他人
- **GIVEN** 过期游客 G1 名下存在预置卡片及新确认保存的卡片，同时存在未过期游客 G2 与正式用户 U1 各自的卡片
- **WHEN** 过期游客清理任务执行
- **THEN** G1 的账号、知识点与全部 `tutor_review_cards` 记录被彻底级联删除，而 G2 与 U1 的全部卡片保持完好无损
