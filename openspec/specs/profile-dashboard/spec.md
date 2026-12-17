# profile-dashboard Specification

## Purpose

为已登录学习者提供只读的个人档案全景：在六个计算机领域上按掌握状态分色展示雷达图，并给出各状态数量、卡片出现次数和与间隔复习一致的今日待复习数，同时保证只读取当前用户的数据，独立游客过期清理后无法再看到这些数字。

## Requirements

### Requirement: 只读返回当前用户的档案汇总
系统 MUST 提供 `GET /api/profile/dashboard`。该接口只读取当前有效 JWT 对应用户的已有记录，返回档案是否已初始化、雷达、六种状态数量、卡片出现次数和今日待复习数，并且不得修改任何知识点的掌握状态、复习盒子或下次复习日期。

#### Scenario: 已登录用户获得自己的汇总
- **GIVEN** 用户 `alice` 持有有效 JWT，名下已有知识点和已保存卡片
- **WHEN** 客户端携带该 JWT 请求 `GET /api/profile/dashboard`
- **THEN** 系统返回 HTTP 200，响应包含 `initialized`、`radar.axes`、`radar.series`、`radar.scaleMax`、`statusCounts`、`cardCount` 与 `dueTodayCount`

#### Scenario: 查询汇总不改写掌握状态、盒子或下次复习日期
- **GIVEN** 用户 `alice` 名下知识点 P1 的 `status`、`box` 与 `nextReviewDate` 已有确定值
- **WHEN** 客户端携带 `alice` 的有效 JWT 请求 `GET /api/profile/dashboard`
- **THEN** 系统返回 HTTP 200，且 P1 的 `status`、`box` 与 `nextReviewDate` 与请求前完全相同

### Requirement: 雷达按领域和掌握状态分别计数
系统 MUST 让 `radar.axes` 按 `code`、`dsa`、`systems`、`network`、`database`、`tooling` 的顺序包含六根轴，并让 `radar.series` 按 `unknown`、`in_progress`、`learned`、`mastered`、`parked`、`blocked` 的顺序包含六块。每块在每根轴上的值，等于该用户处于该状态且领域包含该轴的知识点个数。

#### Scenario: 跨领域知识点在每个领域各计一次
- **GIVEN** 当前用户有知识点 P1（`mastered`，领域为 `database` 与 `dsa`）和 P2（`learned`，领域为 `database`）
- **WHEN** 客户端请求 `GET /api/profile/dashboard`
- **THEN** `database` 轴上 `mastered` 为 1、`learned` 为 1，`dsa` 轴上 `mastered` 为 1、`learned` 为 0；响应中没有第七块合计序列，且 `database` 轴上六块之和为 2

#### Scenario: 同一知识点的重复领域只计一次
- **GIVEN** 当前用户有知识点 P3（`in_progress`，领域列表为 `code`、`code`）
- **WHEN** 客户端请求 `GET /api/profile/dashboard`
- **THEN** `code` 轴上 `in_progress` 为 1

#### Scenario: 没有合法领域的知识点不进入任何轴
- **GIVEN** 当前用户有知识点 P4（`unknown`，领域列表为空）和 P5（`parked`，领域仅含无法识别的 `magic`，另含合法领域 `systems`）
- **WHEN** 客户端请求 `GET /api/profile/dashboard`
- **THEN** P4 不出现在任何轴上；P5 只在 `systems` 轴的 `parked` 上计 1，`magic` 不产生新的轴

#### Scenario: 无法识别的状态不进入六块
- **GIVEN** 当前用户有一条状态为 `foo`、领域为 `network` 的知识点
- **WHEN** 客户端请求 `GET /api/profile/dashboard`
- **THEN** 六块在 `network` 轴上都不因该知识点增加，六根轴与六块仍然齐全

#### Scenario: 轴和状态使用固定中文名称
- **WHEN** 客户端请求 `GET /api/profile/dashboard`
- **THEN** 六根轴的名称依次为「编程与代码」「数据结构与算法」「操作系统与底层」「计算机网络」「数据库与存储」「工程工具与部署」，六块的名称依次为「未知」「学习中」「新学会」「已掌握」「已搁置」「卡住」

### Requirement: 六块共用刻度且空数据仍返回六根轴
系统 MUST 为六块使用同一个 `radar.scaleMax`。该上限等于全部六块在六根轴上的最大个数；六块全为 0 时上限为 1。接口 MUST 始终返回全部六块，包括数值全为 0 的块。

#### Scenario: 没有任何知识点时六根轴仍在且刻度为 1
- **GIVEN** 当前用户没有任何知识点
- **WHEN** 客户端请求 `GET /api/profile/dashboard`
- **THEN** 系统返回 HTTP 200，`radar.axes` 仍为六根轴，六块的每个值都是 0，`radar.scaleMax` 为 1

#### Scenario: 刻度取全部六块中的最大值
- **GIVEN** 当前用户在 `network` 上有 5 个 `unknown` 知识点，在 `database` 上有 2 个 `learned` 知识点，其余状态与领域都是 0
- **WHEN** 客户端请求 `GET /api/profile/dashboard`
- **THEN** `radar.scaleMax` 为 5，`network` 轴的 `unknown` 为 5，`database` 轴的 `learned` 为 2

### Requirement: 六种掌握状态数量按知识点计
系统 MUST 在 `statusCounts` 中返回 `unknown`、`in_progress`、`learned`、`mastered`、`parked`、`blocked` 六种状态各自的知识点个数。一个知识点只计入它当前的一种状态；某种状态没有知识点时，该数量为 0。

#### Scenario: 每个知识点只计入一种状态且零值仍返回
- **GIVEN** 当前用户有 1 个 `mastered`、1 个 `learned`、1 个 `unknown`、1 个 `in_progress` 知识点，没有 `parked` 或 `blocked` 知识点；其中 `mastered` 知识点同时属于两个领域
- **WHEN** 客户端请求 `GET /api/profile/dashboard`
- **THEN** `statusCounts` 为 `mastered: 1`、`learned: 1`、`unknown: 1`、`in_progress: 1`、`parked: 0`、`blocked: 0`

#### Scenario: 没有合法领域的知识点仍计入状态数量
- **GIVEN** 当前用户只有 1 个领域列表为空的 `unknown` 知识点
- **WHEN** 客户端请求 `GET /api/profile/dashboard`
- **THEN** `statusCounts.unknown` 为 1，六根轴上的六块仍全为 0

### Requirement: 卡片数按已保存卡片上的出现次数计
系统 MUST 将 `cardCount` 计为已保存卡片上的知识点出现次数：每张卡的主知识点计 1 次，关联知识点列表中的每一项再计 1 次。同一知识点出现在多张卡上时重复计。没有已保存卡片时 `cardCount` 为 0。

#### Scenario: 主知识点与关联知识点都计入且跨卡重复计
- **GIVEN** 当前用户已保存卡片 C1（主知识点 P1，关联知识点 P2 与 P3）和 C2（主知识点 P2，没有关联知识点）
- **WHEN** 客户端请求 `GET /api/profile/dashboard`
- **THEN** `cardCount` 为 4

#### Scenario: 没有已保存卡片时卡片数为 0
- **GIVEN** 当前用户有知识点，但没有已保存卡片，也没有尚未确认保存的制卡预览
- **WHEN** 客户端请求 `GET /api/profile/dashboard`
- **THEN** `cardCount` 为 0

#### Scenario: 尚未保存的制卡预览不计入卡片数
- **GIVEN** 当前用户只生成过一张制卡预览，还没有确认保存
- **WHEN** 客户端请求 `GET /api/profile/dashboard`
- **THEN** `cardCount` 为 0

### Requirement: 今日待复习数与未筛选复习看板一致
系统 MUST 使 `dueTodayCount` 等于同一用户在不带 `domain` 与 `keyword` 时请求 `GET /api/reviews/board` 得到的 `dueTodayCount`。该数字只统计已保存且到期的卡片，按卡片去重。

#### Scenario: 已制卡且到期的卡片按卡片去重
- **GIVEN** 当前用户拥有 4 张已保存知识卡片：C1（`learned`、到期日为昨日、领域 `database`）、C2（`mastered`、到期日为今日、领域 `network`）、C3（`mastered`、到期日为今日、领域 `systems` 与 `database`）、C4（`mastered`、到期日为 10 天后、领域 `systems`），另有 1 个 `learned` 且到期但尚未制卡的知识点
- **WHEN** 客户端先后请求 `GET /api/profile/dashboard` 与不带筛选条件的 `GET /api/reviews/board`
- **THEN** 两处的今日待复习数都是 3；C3 虽然跨两个领域，仍然只算 1 张卡片；C4 与尚未制卡的知识点都不计入

#### Scenario: 到期日为空的已制卡记录计入今日待复习
- **GIVEN** 当前用户有 1 张已保存卡片，其主知识点为 `learned` 且 `nextReviewDate` 为空
- **WHEN** 客户端请求 `GET /api/profile/dashboard` 与不带筛选条件的 `GET /api/reviews/board`
- **THEN** 两处的今日待复习数都是 1

### Requirement: 个人档案页展示可勾选的分色雷达与数量
前端 `/profile` MUST 替换占位页，并展示汇总中的六块雷达、六种状态数量、卡片数和今日待复习数。初次进入时六块都绘制。用户可以取消任意块；取消后，其余块的数值和页面使用的刻度都保持为接口返回的原值。六块全部取消时，六根轴仍然可见，且不绘制任何一块。页面不提供修改掌握状态、复习盒子、下次复习日期，以及合并、删除或导出的控件。

#### Scenario: 初次进入看到六块和三项数量
- **GIVEN** 已登录用户的汇总中六块都有返回，`statusCounts`、`cardCount` 与 `dueTodayCount` 已确定
- **WHEN** 用户第一次打开 `/profile`
- **THEN** 页面同时画出六块，并显示六种状态数量、卡片数和今日待复习数；六块颜色分别为 `unknown` 灰、`in_progress` 靛、`learned` 蓝、`mastered` 绿、`parked` 琥珀、`blocked` 红

#### Scenario: 取消勾选不改变其余块的形状
- **GIVEN** 汇总的 `radar.scaleMax` 为 5，其中最大格来自 `unknown`，`learned` 在 `database` 轴上为 2
- **WHEN** 用户取消「未知」，只保留「新学会」
- **THEN** 页面只绘制蓝色的「新学会」一块，`database` 轴上该块仍对应 2，页面刻度仍为 5

#### Scenario: 全部取消勾选时只留六根轴
- **GIVEN** 用户正在查看已经画出六块的 `/profile`
- **WHEN** 用户取消全部六块
- **THEN** 六根轴仍然可见，页面上没有任何一块雷达多边形，六种状态数量、卡片数和今日待复习数仍保持显示

#### Scenario: 页面不提供档案编辑或导出
- **WHEN** 已登录用户查看 `/profile`
- **THEN** 页面上不存在修改掌握状态、复习盒子、下次复习日期，以及合并、删除或导出档案的控件

### Requirement: 未登录进入登录页且未定级仍展示真实计数
未登录访问 `/profile` 时，系统 MUST 打开登录页，并且不展示档案数字。已登录但档案未初始化时，系统 MUST 留在 `/profile`，展示该用户的真实汇总，并提供前往 `/onboarding` 的定级入口。页面不得把默认档位画成雷达数值。

#### Scenario: 未登录访问个人档案页
- **GIVEN** 浏览器没有有效登录态
- **WHEN** 用户打开 `/profile`
- **THEN** 页面进入登录页，不展示雷达、状态数量、卡片数或今日待复习数

#### Scenario: 未定级且没有学习记录时展示全 0
- **GIVEN** 已登录用户的档案 `initialized` 为 false，且名下没有知识点和已保存卡片
- **WHEN** 用户打开 `/profile`
- **THEN** 页面留在 `/profile`，六根轴都在，六块的值都是 0，刻度为 1，六种状态数量、卡片数和今日待复习数都是 0，并提供前往 `/onboarding` 的入口

#### Scenario: 未定级但已有学习记录时展示真实计数
- **GIVEN** 已登录用户的档案 `initialized` 为 false，名下已有 1 个领域为 `code` 的 `learned` 知识点
- **WHEN** 用户打开 `/profile`
- **THEN** 页面留在 `/profile`，`code` 轴上的「新学会」为 1，状态数量中的「新学会」为 1，雷达数值不是六根轴上的默认档位，并提供前往 `/onboarding` 的入口

### Requirement: 汇总按当前用户隔离并随游客过期清理消失
没有有效 JWT 时，`GET /api/profile/dashboard` MUST 返回 HTTP 401，且响应不包含任何用户的数量。有效 JWT 只能读到该用户自己的汇总。独立游客被过期清理后，其原 JWT 再请求该接口 MUST 返回 HTTP 401；其他游客和正式用户的汇总保持不变。

#### Scenario: 没有有效 JWT 时拒绝汇总
- **WHEN** 客户端不携带 JWT，或携带无效 JWT，请求 `GET /api/profile/dashboard`
- **THEN** 系统返回 HTTP 401，响应中不包含雷达、状态数量、卡片数或今日待复习数

#### Scenario: 两个用户彼此看不到对方的档案数字
- **GIVEN** 用户 `alice` 在 `network` 上有 2 个 `mastered` 知识点，用户 `bob` 在 `database` 上有 1 个 `learned` 知识点
- **WHEN** 客户端分别携带两人的有效 JWT 请求 `GET /api/profile/dashboard`
- **THEN** `alice` 的 `network` 轴 `mastered` 为 2，且不包含 `bob` 的 `learned`；`bob` 的 `database` 轴 `learned` 为 1，且不包含 `alice` 的 `mastered`

#### Scenario: 过期游客清理后不能再读取自己或别人的汇总
- **GIVEN** 游客 A 与游客 B 各自持有有效 JWT，游客 A 已过期，游客 B 未过期，另有正式用户 U1
- **WHEN** 过期游客清理任务执行后，分别用三人清理前的 JWT 请求 `GET /api/profile/dashboard`
- **THEN** 游客 A 得到 HTTP 401；游客 B 与 U1 仍得到 HTTP 200，且数字与清理前各自的汇总一致
