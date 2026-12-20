# tutoring-session Specification

## Purpose

提供基于学习者个人知识基线的四阶段苏格拉底式辅导会话能力（记忆闪回、选择卡点、分步拆解、迁移小测验），通过确定性状态机严格控制阶段流转与掌握状态落库，并支持流式分步讲解、结构化判分、对话持久化与断点恢复。

## Requirements

### Requirement: 启动辅导会话与记忆闪回判定
系统 MUST 提供 `POST /api/sessions` 接口，接收用户问题后检索当前用户的个人知识点并由状态机决定初始阶段：命中高度相似且满足闪回条件（`box < 4` 且距上次学会或复习满 3 天）的旧知识点时进入 `flashback` 阶段并返回旧记录的卡点、关键材料、用户原话与 AI 补充；否则直接进入 `diagnose` 阶段并生成一句话全貌与具体卡点菜单（末项固定为自定义输入项）。

#### Scenario: 命中满足条件的旧知识点进入完整记忆闪回
- **GIVEN** 已登录用户存在 `box = 2` 且 `learnedAt` 距今满 4 天的知识点「TCP TIME_WAIT 与四次挥手」
- **WHEN** 客户端向 `POST /api/sessions` 提交与 TIME_WAIT 高度相似的问题
- **THEN** 系统返回 HTTP 200，新会话初始阶段 `phase` 为 `flashback`，响应包含该旧知识点的 `stickingPoint`、`keyMaterial`、`userWords` 与 `aiNote`，且界面提供「想起来了」与「忘了，重新学」两个操作

#### Scenario: 盒子达到第 4 盒不再触发完整记忆闪回
- **GIVEN** 已登录用户存在 `box = 4`、`status = mastered` 的知识点「写时复制 (Copy-on-Write)」
- **WHEN** 客户端向 `POST /api/sessions` 提交与写时复制高度相似的问题
- **THEN** 系统不进入 `flashback` 阶段，而是直接进入 `diagnose` 阶段，并在上下文中仅返回该旧知识点的关联提示用于说明与已学内容的关系

#### Scenario: 未定级用户启动会话按全 L0 兜底
- **GIVEN** 新注册用户的 `profileInitialized` 为 `false`
- **WHEN** 客户端向 `POST /api/sessions` 提交学习问题
- **THEN** 系统正常创建会话并按全部 6 个领域均为 `L0` 的基线进入诊断，不阻断学习，并在响应中标记 `profileInitialized: false` 供前端展示温和的定级提醒

### Requirement: 记忆闪回决策流转
系统 MUST 提供 `POST /api/sessions/{sessionId}/flashback` 接口，在会话处于 `flashback` 阶段时接收用户选择（`remembered` 或 `forgot`）并由状态机更新会话阶段：选「忘了，重新学」时绑定原知识点并转入 `diagnose` 阶段；选「想起来了」时直接沿用原知识点转入 `explain` 阶段结合当前问题讲透，不新建重复知识点。

#### Scenario: 用户在闪回阶段选择忘了重新学
- **GIVEN** 会话处于 `flashback` 阶段且关联候选旧知识点 P1
- **WHEN** 客户端向 `POST /api/sessions/{sessionId}/flashback` 提交 `{"decision": "forgot"}`
- **THEN** 系统返回 HTTP 200，状态机将会话 `phase` 更新为 `diagnose`、绑定 `pointId = P1.id` 并记录 `flashbackForgot = true`，同时生成针对当前问题的卡点候选菜单

#### Scenario: 用户在闪回阶段选择想起来了
- **GIVEN** 会话处于 `flashback` 阶段且关联候选旧知识点 P1
- **WHEN** 客户端向 `POST /api/sessions/{sessionId}/flashback` 提交 `{"decision": "remembered"}`
- **THEN** 系统返回 HTTP 200，状态机将会话 `phase` 更新为 `explain`、绑定 `pointId = P1.id` 且不创建新知识点

#### Scenario: 非闪回阶段调用闪回决策被拒绝
- **GIVEN** 会话当前 `phase` 为 `explain`
- **WHEN** 客户端调用 `POST /api/sessions/{sessionId}/flashback`
- **THEN** 系统返回 HTTP 400 并说明当前阶段不允许执行闪回决策，不修改会话状态

### Requirement: 选择卡点与知识点去重绑定
系统 MUST 提供 `POST /api/sessions/{sessionId}/checkpoint` 接口，在会话处于 `diagnose` 阶段时接收用户勾选的卡点选项或自定义卡点文本，识别候选相似知识点以防重复建档，经用户确认绑定旧知识点或新建知识点后，由状态机将知识点状态置为 `in_progress`（若原为 `mastered` 且非遗忘则不降级）并将会话推进至 `explain` 阶段。

#### Scenario: 确认卡点新建知识点并进入分步拆解
- **GIVEN** 会话处于 `diagnose` 阶段且不存在高度相似的未绑定旧知识点
- **WHEN** 客户端向 `POST /api/sessions/{sessionId}/checkpoint` 提交所选卡点与规范知识点名称及所属领域
- **THEN** 系统返回 HTTP 200，创建 `status = in_progress` 的新知识点记录并关联到该会话，状态机将会话 `phase` 更新为 `explain`

#### Scenario: 存在相似知识点时要求确认去重
- **GIVEN** 会话处于 `diagnose` 阶段，且当前用户名下已存在语义高度相似的知识点 P2
- **WHEN** 客户端首次提交卡点但未传 `pointId` 且未传 `forceNew: true`
- **THEN** 系统返回 HTTP 200 且响应包含 `needsConfirmation: true` 与候选知识点 P2 信息，会话仍保持 `diagnose` 阶段；客户端再次提交并携带 `pointId = P2.id`（或 `forceNew: true`）后，系统完成绑定并进入 `explain` 阶段

### Requirement: 注入个人知识基线的 SSE 流式分步讲解
系统 MUST 提供 `POST /api/sessions/{sessionId}/explain/stream` 接口，以 `text/event-stream`（SSE）流式返回分步拆解讲解内容；每次请求仅推进 1 个逻辑步骤并附带微互动提问，请求前 MUST 将当前用户的 6 领域档位、已知词、未知词、熟悉语言、讲解方式偏好、禁用词替换规则、防高估边界及公共教材检索片段注入模型上下文，流结束后将本轮用户与助手消息持久化入库。

#### Scenario: 流式获取下一步讲解并持久化消息
- **GIVEN** 会话处于 `explain` 阶段，当前用户 `systems` 档位为 `L1`、偏好语言为 `Java`、存在禁用词与防高估边界
- **WHEN** 客户端携带有效 JWT 向 `POST /api/sessions/{sessionId}/explain/stream` 发送用户回复或快捷指令（如「继续」「没懂」「换个说法」）
- **THEN** 系统返回 `Content-Type: text/event-stream` 响应，按分片推送助手讲解文本与最终完成事件（含当前步骤序号），且流结束后查询 `GET /api/sessions/{sessionId}` 可完整读到本轮用户消息与助手消息

#### Scenario: 非讲解阶段请求流式讲解被状态机拦截
- **GIVEN** 会话处于 `diagnose` 或 `completed` 阶段
- **WHEN** 客户端调用 `POST /api/sessions/{sessionId}/explain/stream`
- **THEN** 系统拒绝进入模型讲解并返回 HTTP 400，不写入错误阶段的消息

### Requirement: 迁移小测验出题、结构化判分与掌握状态落库
系统 MUST 提供 `POST /api/sessions/{sessionId}/quiz/start` 将会话从 `explain` 推进至 `quiz` 阶段并生成微变式迁移场景题，以及 `POST /api/sessions/{sessionId}/quiz/submit` 对用户作答执行结构化判分并经 Java 状态机校验落库：当场答对迁移题上限记为 `learned`（新学会），隔天及以后不靠提示独立答对才记为 `mastered`（已掌握），且用户复述原话 MUST 原样保存至 `userWords`，AI 纠偏写入 `aiNote`。

#### Scenario: 当场答对迁移题记为新学会并原样保存原话
- **GIVEN** 会话处于 `quiz` 阶段，关联知识点为今天新创建的知识点，用户未请求提示
- **WHEN** 客户端向 `POST /api/sessions/{sessionId}/quiz/submit` 提交用户自己的原话作答，且结构化判分通过全部必答因果要点
- **THEN** 系统返回 HTTP 200，状态机将知识点状态记为 `learned`（不直接记为 `mastered`）、`evidence` 为 `transfer_passed`、`learnedAt` 为今日、`userWords` 与用户提交原文完全一致、纠偏建议写入 `aiNote`，会话标记为 `completed`

#### Scenario: 隔天及以后不靠提示独立答对升级为已掌握
- **GIVEN** 会话处于 `quiz` 阶段，关联旧知识点原状态为 `learned` 且 `learnedAt` 早于今日（本地自然日差 ≥ 1），用户未请求提示
- **WHEN** 客户端向 `POST /api/sessions/{sessionId}/quiz/submit` 提交作答且结构化判分通过
- **THEN** 系统返回 HTTP 200，状态机将知识点状态升级为 `mastered`，并写入一条 `via = session` 的复习日志记录

#### Scenario: 迁移题答偏时给出逐点反馈并允许修正或复述保底
- **GIVEN** 会话处于 `quiz` 阶段，用户首次提交的作答遗漏关键因果要点
- **WHEN** 客户端调用 `POST /api/sessions/{sessionId}/quiz/submit`
- **THEN** 系统返回 HTTP 200，响应包含答对要点、遗漏要点、温和反例提示与 `passed: false`，会话保持 `quiz` 阶段不强行结案；若用户随后结合提示修正答对则记为 `learned`（`evidence: transfer_hinted`），仅复述正确则记为 `learned`（`evidence: retold`）

### Requirement: 搁置断点与前置断层熔断
系统 MUST 提供 `POST /api/sessions/{sessionId}/park` 与 `POST /api/sessions/{sessionId}/block` 接口：用户在小测验完成前主动结束时，状态机将知识点记为 `parked`（搁置）并保存精确 `breakpoint`；当前置知识缺口过大无法顺带补齐时，状态机触发熔断将知识点记为 `blocked`（卡住），记录 `stuckReason` 与所缺前置概念名 `blockedBy`。

#### Scenario: 小测验前主动搁置并保存断点
- **GIVEN** 会话处于 `explain` 第 2 步，尚未完成小测验
- **WHEN** 客户端向 `POST /api/sessions/{sessionId}/park` 提交搁置请求（可附带或由系统提炼当前断点描述）
- **THEN** 系统返回 HTTP 200，关联知识点状态更新为 `parked` 且 `breakpoint` 非空，会话状态标记为 `parked`，后续查询未完成列表时可见该知识点与断点

#### Scenario: 前置知识断层过大触发熔断记为卡住
- **GIVEN** 会话处于 `explain` 或 `quiz` 阶段，发现用户缺少关键前置概念「TLB 地址转换缓冲」
- **WHEN** 客户端向 `POST /api/sessions/{sessionId}/block` 提交 `stuckReason` 与 `blockedBy`
- **THEN** 系统返回 HTTP 200，关联知识点状态更新为 `blocked` 并持久化 `stuckReason` 与 `blockedBy`，会话状态标记为 `blocked`

### Requirement: 对话持久化、刷新恢复与从搁置继续
系统 MUST 提供 `GET /api/sessions`（含近期会话与 `in_progress`/`parked`/`blocked` 未完成知识点列表）与 `GET /api/sessions/{sessionId}`（返回完整阶段、绑定知识点、断点、当前卡点菜单/闪回上下文及按时间排序的全部历史消息），并支持通过 `POST /api/sessions/resume/{pointId}` 从搁置或卡住知识点继续恢复学习。

#### Scenario: 刷新页面恢复当前会话阶段与历史消息
- **GIVEN** 用户在某次 `explain` 阶段会话中已进行 3 轮对话
- **WHEN** 用户刷新浏览器页面，前端重新请求 `GET /api/sessions/{sessionId}`
- **THEN** 系统返回 HTTP 200，完整还原当前 `phase`、当前步骤号、绑定知识点详情、断点信息与全部 3 轮用户/助手消息，用户可无缝继续第 4 步

#### Scenario: 从搁置知识点继续学习恢复断点
- **GIVEN** 当前用户名下存在 `status = parked`、带有 `breakpoint` 的知识点「MySQL 间隙锁与幻读」
- **WHEN** 用户在左侧未完成列表点击该知识点触发 `POST /api/sessions/resume/{pointId}`
- **THEN** 系统返回 HTTP 200，创建或恢复对应活跃会话并载入原 `breakpoint` 与历史消息，提示用户从断点继续或重新开始

### Requirement: 前端辅导工作台交互体验
前端 `/workspace` 页面 MUST 提供完整的辅导工作台界面：左侧展示新建会话入口、历史会话与未完成（`in_progress`/`parked`/`blocked`）知识点列表；顶部展示四阶段进度条（记忆闪回 → 选择卡点 → 分步拆解 → 迁移小测验）及当前知识点状态；主区域根据当前阶段渲染闪回对比卡片、多选卡点菜单、SSE 逐字流式讲解消息与快捷操作按钮、以及小测验作答与结构化判分反馈卡片。工作台左右两栏 MUST 铺满主框架内容区的剩余高度，两栏底边与内容区底边对齐，底部不得再留出一块与面板分离的空白背景。

#### Scenario: 用户在工作台完成端到端四阶段学习操作
- **GIVEN** 已登录用户进入 `/workspace` 页面
- **WHEN** 用户输入 CS 问题发起新会话、在卡点菜单勾选卡点确认、通过流式对话推进讲解步骤、点击进入小测验并提交自己的理解作答
- **THEN** 顶部四阶段进度条随服务端返回的状态机阶段同步推进，讲解内容逐字流式呈现，小测验提交后清晰展示答对要点、遗漏要点、原话记录与最新掌握状态

#### Scenario: 工作台铺满内容区
- **WHEN** 已登录用户打开 `/workspace`
- **THEN** 左侧会话栏和右侧辅导区向下铺满主内容区，两栏底边贴近内容区底边，面板下方不再露出一块空的灰底

### Requirement: 工作台会话栏可收起和展开
`/workspace` 的左侧会话栏 MUST 可以收起和展开。展开时辅导区左缘 MUST 有测试 id 为 `workspace-sidebar-toggle` 的按钮，无障碍名称为「收起侧栏」。收起时会话栏 MUST 完全离开视野，不留窄轨，「发起新提问」和列表都不可见，辅导区补上这块宽度；同一颗按钮留在辅导区左缘，无障碍名称改为「展开侧栏」。收起和展开 MUST 像抽屉一样滑动：栏内文字和按钮保持原来的宽度，整栏平移进出。过渡大约 240 毫秒；用户代理要求减少动效时 MUST 在触发的那一帧完成切换。窗口变窄 MUST 不自动收起。

#### Scenario: 收起后只留辅导区左缘按钮
- **WHEN** 已登录用户在 `/workspace` 点击 `workspace-sidebar-toggle` 收起会话栏
- **THEN** 左侧「发起新提问」、未完成列表和近期会话都不可见，辅导区变宽，辅导区左缘仍能看到展开按钮；当前会话内容和阶段不变

#### Scenario: 再点一次展开会话栏
- **GIVEN** 工作台会话栏已收起
- **WHEN** 用户再次点击 `workspace-sidebar-toggle`
- **THEN** 会话栏恢复原来的宽度，「发起新提问」和列表重新可见，按钮的无障碍名称回到「收起侧栏」

#### Scenario: 收起过程保持栏内原宽
- **WHEN** 用户点击收起，过渡尚未结束
- **THEN** 栏内「发起新提问」保持原来的宽度，整栏向左滑出，文字不被挤窄

#### Scenario: 窄窗口不自动收起
- **WHEN** 窗口宽度小于 1024px，且用户没有点击收起按钮
- **THEN** 会话栏保持当前展开或收起状态，不因为窗口变窄而自行收起

### Requirement: 工作台会话栏收起状态只记在本机
第一次进入且本机没有记录时，会话栏 MUST 默认展开。收起或展开后的选择 MUST 只记在本机，刷新和再次打开 `/workspace` 后保持上次选择。点击收起或展开 MUST 不发出接口请求。本机存储不可用时，这次查看仍先切换，刷新后回到展开。这条记录 MUST 不按用户 id 区分，退出登录 MUST 不清除它。收起或展开 MUST 不改变会话阶段、掌握状态或任何接口字段。独立游客过期清理仍只删除服务端数据，不把这条本机记录当作清理依据。

#### Scenario: 刷新后保持上次的收起选择
- **WHEN** 用户收起会话栏后刷新 `/workspace`
- **THEN** 会话栏仍是收起状态；恢复这个选择本身不发出接口请求

#### Scenario: 没有本机记录时默认展开
- **WHEN** 这个浏览器还没有工作台会话栏的收起记录，用户打开 `/workspace`
- **THEN** 左侧会话栏展开，「发起新提问」可见

#### Scenario: 收起不改变隔离和游客数据
- **WHEN** 独立游客收起自己工作台的会话栏
- **THEN** 这次操作不读取其他用户的会话，也不写入服务端；该游客过期并被清理后，其会话、消息和知识点仍按原规则级联删除

### Requirement: 游客辅导会话的数据隔离与过期清理
系统 MUST 在所有 `/api/sessions/**` 接口中严格按当前 JWT 解析出的 `userId` 校验会话与知识点归属，拒绝任何跨用户访问或修改；独立游客账号在辅导会话中产生的所有 `tutor_study_sessions`、`tutor_session_messages`、`tutor_knowledge_points` 与 `tutor_review_logs` 记录均仅属于该游客，并在游客超过 24 小时过期清理时彻底级联删除。

#### Scenario: 跨用户访问他人会话被拒绝且游客过期后彻底清理
- **GIVEN** 游客 A 创建了会话 S1 并产生多条消息，游客 B 持有独立的有效 JWT
- **WHEN** 游客 B 请求 `GET /api/sessions/{S1.id}` 或向 S1 发送讲解/判分请求；以及随后游客 A 过期并触发清理任务
- **THEN** 游客 B 的跨用户请求均返回 HTTP 404 或 HTTP 403 且不泄露 S1 任何内容；清理任务执行后，游客 A 的全部会话、消息、知识点与复习日志均被彻底删除，游客 B 与正式用户数据完好无损
