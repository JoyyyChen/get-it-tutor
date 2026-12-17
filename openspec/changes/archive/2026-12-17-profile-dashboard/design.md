# Design：个人档案页（profile-dashboard）

## Context

见 `proposal.md` 的 Why。与本设计直接相关的现状：

- `/profile` 仍指向 `PlaceholderModuleView`，路由已经要求登录；`MainLayout` 已有指向 `/profile` 的导航，也已有未定级引导条。
- `GET /api/profile/baseline` 在未定级时返回 `initialized: false`，并附带六域默认档位 L1。档案页不读取这些档位。
- 知识点存在 `tutor_knowledge_points`，领域在 `domainsJson`，状态为 `unknown`、`in_progress`、`learned`、`mastered`、`parked`、`blocked` 之一。一张已保存卡片在 `tutor_review_cards`，含 `primaryPointId` 与 `relatedPointIdsJson`。
- `ReviewService.getReviewBoard` 在不传领域和关键词时，用已保存且主知识点为 `learned` 或 `mastered`、到期日为空或不晚于今天的卡片计算 `dueTodayCount`，按卡片去重。
- `JwtAuthFilter` 对 `/api/**` 的缺失、无效、已删除用户和已过期游客令牌直接返回 HTTP 401。游客删除走 `tutor_users` 的级联，会一并删除档案、知识点和卡片。
- 前端技术栈已包含 Vue 3、Element Plus 和 Tailwind，`package.json` 里还没有 ECharts。

## Goals / Non-Goals

**Goals:**

- 页面对外仍是一次只读的 `GET /api/profile/dashboard`，返回规格里的雷达、状态数量、卡片出现次数和今日待复习数。服务内部调用未筛选复习看板，只取 `dueTodayCount`。
- 今日待复习数直接取未筛选复习看板的结果，避免复制一套到期判断。
- 页面勾选只影响绘制哪些块，不向接口传筛选，也不改写刻度。

**Non-Goals:**

- 不新增统计表，不改 `schema.sql`。
- 不修改 `ReviewService` 的到期判定，也不修改 `GET /api/profile/baseline` 的默认档位。
- 不把勾选结果存进数据库或本地存储。
- 不引入第二套图表库，不把档案页接到模型调用。

## Decisions

### 决策 1：现算汇总，不落统计表

档案服务按当前 `userId` 读取该用户的知识点和已保存卡片，在内存里完成计数。`initialized` 只看 `tutor_profiles` 是否存在且已初始化；没有档案行时返回 `false`。

选择现算，是因为这些数字都能从现有行推导，而且游客清理已经会删掉来源行。单独的统计表还要在每次辅导、制卡和复习后同步，漏一次就会和页面不一致，也可能在游客清理后残留。

### 决策 2：新接口挂在现有档案控制器上

在 `ProfileController` 增加 `GET /api/profile/dashboard`，继续用该类已有的当前用户解析：没有用户上下文时返回 HTTP 401。业务字段放在现有 `ApiResponse` 的 `data` 中，形状与 `specs/profile-dashboard/spec.md` 一致：`initialized`、`radar.axes`、`radar.series`、`radar.scaleMax`、`statusCounts`、`cardCount`、`dueTodayCount`。

轴顺序固定为 `code`、`dsa`、`systems`、`network`、`database`、`tooling`，名称取 `DefaultVocabCatalog` 里的中文名。六块顺序固定为 `unknown`、`in_progress`、`learned`、`mastered`、`parked`、`blocked`，名称依次为「未知」「学习中」「新学会」「已掌握」「已搁置」「卡住」。

不扩展 `GET /api/profile/baseline`。那个接口要继续表达定级基线；把汇总塞进去会让未定级时的默认 L1 和档案计数混在同一次响应里。

### 决策 3：雷达、状态数量和卡片数的算法

- 状态属于六种已知状态时，`statusCounts` 加 1。其他状态整条忽略。
- 领域列表去掉空白、无法识别的代号和同一条里的重复领域。每个剩下的合法领域，在对应状态的那一块上加 1。领域列表为空时，只留在状态数量里。
- `radar.scaleMax` 取六块所有格子的最大值；最大值为 0 时取 1。
- `cardCount` 等于每张已保存卡片的 `1 + 关联列表长度` 之和。关联列表按库里的原样逐项计数，不因为关联知识点已删除或与主知识点重复而减项。列表为空或缺失时长度按 0。未保存的预览不在这张表里，自然不会计入。

### 决策 4：今日待复习数调用未筛选看板

`ProfileDashboardService` 调用 `ReviewService.getReviewBoard(userId, null, null)`，只取返回的 `dueTodayCount`。不把 `byDomain` 的分领域数字加总，也不把未制卡到期知识点算进去。

这样两处数字共用同一次判定。代价是档案请求会多读一遍该用户的知识点和卡片。单用户数据量很小，优先保证和已归档看板一致。

### 决策 5：页面用 ECharts 雷达图，勾选只留在浏览器里

前端安装 `echarts`，由新的 `ProfileView.vue` 替换 `/profile` 占位组件。路由仍要求登录。新增 `getDashboard`，类型与接口字段对齐。

图表始终使用接口返回的六根轴，每根轴的最大值都是 `radar.scaleMax`。勾选框使用 Element Plus，初次六项全选，状态只放在组件内存里。绘制时只把选中的块放进雷达数据；一项都不选时数据为空，六根轴保留。取消勾选后不重新请求，也不按可见块重算最大值。

六块颜色固定为：未知 `#94a3b8`，学习中 `#4f46e5`，新学会 `#2563eb`，已掌握 `#16a34a`，已搁置 `#d97706`，卡住 `#dc2626`。填充透明度约 0.18，描边保持不透明。重叠时按「未知、已搁置、卡住、学习中、新学会、已掌握」从下往上画，让绿色和蓝色留在上层。接口里的序列顺序不变。

未初始化时，页面顶部给出前往 `/onboarding` 的入口，下面仍渲染真实计数。`MainLayout` 里已有的未定级引导条保持原样。雷达图下方用一句话说明：跨领域知识点会在每个领域各计一次，状态数量则按知识点计一次。页面不放置修改状态、盒子、复习日期、合并、删除或导出的按钮。

## Risks / Trade-offs

- [Risk] 档案请求再调用未筛选看板，会把该用户的知识点和卡片读第二遍。→ 接受这次重复读取；不复制 `isDue` 和可复习状态判断。
- [Risk] 六块同时填充时中心会叠在一起，读不清。→ 使用低透明度，并允许用户只留「已掌握」和「新学会」两块；常用的两块画在上层。
- [Risk] 实现时若按可见块重算最大值，取消「未知」后其余块会被放大。→ 图表最大值只取响应里的 `radar.scaleMax`。
- [Risk] 关联列表里的过期或重复编号被「帮忙」去掉后，卡片数会小于规格。→ 卡片数按已保存列表的项数相加，不在汇总时清洗列表。
- [Risk] 未定级用户误把基线接口的默认 L1 画进雷达。→ 档案页只调用 `GET /api/profile/dashboard`，不读取 `baseline.tiers`。

## Migration Plan

1. 先部署只增加 `GET /api/profile/dashboard` 的后端。旧前端不调用它，原有接口保持原样。
2. 再部署替换 `/profile` 的前端。没有数据库迁移。
3. 回滚时把 `/profile` 指回占位页并去掉新接口即可。没有新表或新列需要回退。

## Open Questions

无。雷达刻度、状态范围、卡片计数、未定级表现和独立汇总接口都已在规格中写死。
