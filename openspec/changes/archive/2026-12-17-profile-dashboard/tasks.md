# Tasks：个人档案页（profile-dashboard）

## 1. 只读汇总服务

- [x] 1.1 新增档案汇总响应对象与 `ProfileDashboardService`：按当前用户现算 `initialized`、六根轴、六块序列、`radar.scaleMax` 与 `statusCounts`。`cardCount` 与 `dueTodayCount` 在本步先返回 0，下一项再接上真实计数。`initialized` 只反映档案是否已保存；雷达不读取基线默认档位。状态数量按知识点计，零值也返回。雷达按合法领域把跨领域知识点计入每一块，同一知识点里的重复领域只计一次，空领域和无法识别的状态或领域不进入雷达。刻度取六块全部格子的最大值，全为 0 时为 1。查询不得修改知识点的 `status`、`box` 或 `nextReviewDate`。编写 `ProfileDashboardServiceTest` 覆盖空数据、六种状态含 `unknown` 与 `in_progress`、跨领域、重复领域、空领域、无法识别的状态和领域、固定轴序与中文名称，以及查询后原字段不变。验证：运行 `cd backend && mvn test -Dtest=ProfileDashboardServiceTest` 全部通过。
- [x] 1.2 在同一服务中把 `cardCount` 计为已保存卡片的主知识点加关联列表项数，关联列表按库中原样计数；`dueTodayCount` 改为调用 `ReviewService.getReviewBoard(userId, null, null)` 的未筛选结果，不把分领域数量相加，也不计入未制卡知识点。在 `ProfileDashboardServiceTest` 增加跨卡重复出现、无卡、未保存预览不计数、四张卡片与到期日为空时两边今日待复习数一致的用例。验证：运行 `cd backend && mvn test -Dtest=ProfileDashboardServiceTest,ReviewServiceTest` 全部通过。

## 2. 汇总接口、用户隔离与游客清理

- [x] 2.1 在 `ProfileController` 增加 `GET /api/profile/dashboard`，业务字段放在现有 `ApiResponse.data` 中，没有有效 JWT 时沿用现有过滤器返回 HTTP 401，且响应不包含数量。编写 `ProfileDashboardControllerTest` 覆盖持有 JWT 时返回 200 和全部字段，以及缺少或无效 JWT 时返回 401。验证：运行 `cd backend && mvn test -Dtest=ProfileDashboardControllerTest` 全部通过。
- [x] 2.2 在 `ProfileDashboardControllerTest` 增加两名用户互不可见的用例，以及过期游客清理用例：清理后该游客原 JWT 请求汇总返回 401，未过期游客和正式用户的汇总与清理前一致。验证：运行 `cd backend && mvn test -Dtest=ProfileDashboardControllerTest,GuestExperienceTest` 全部通过。

## 3. 个人档案页

- [x] 3.1 在前端安装 `echarts`，新增档案汇总的响应类型和 `getDashboard` 请求。页面之后只调用这个接口，不请求 `GET /api/profile/baseline` 来画雷达。验证：运行 `cd frontend && npm install echarts && npm run type-check`，类型检查通过。
- [x] 3.2 新增 `ProfileView.vue`，把 `/profile` 从占位页换成该视图，并保留现有登录守卫，未登录仍进入登录页。初次进入绘制全部六块，颜色按设计中的灰、靛、蓝、绿、琥珀、红。勾选只决定绘制哪些块，刻度始终使用接口返回的 `radar.scaleMax`；六块都取消时保留六根轴且不画多边形。页面显示六种状态数量、卡片数和今日待复习数。雷达图下方说明：跨领域知识点会在每个领域各计一次，状态数量按知识点计一次。未初始化时留在本页并提供前往 `/onboarding` 的入口。不提供修改掌握状态、盒子、下次复习日期、合并、删除或导出的控件，也不改 `MainLayout` 已有的未定级引导条。验证：运行 `cd frontend && npm run type-check && npm run build`，构建成功。

## 4. 回归

- [x] 4.1 确认本次只读接口和档案页没有破坏前五次变更。验证：依次运行 `cd backend && mvn test` 与 `cd frontend && npm run type-check && npm run build`，两条命令的退出码都为 0。

## Workflow follow-up

- 用户确认本规划并明确要求实现后，再按 `openspec-apply-change` 逐项实施并勾选任务。
- 全部任务勾选完成后，使用 `openspec-archive-change` 归档 `profile-dashboard`，并从 `openspec/decisions.md` 删除「第 6 次变更：个人档案页」对应段落。
