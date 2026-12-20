# knowledge-baseline Specification

## Purpose

为每位学习者建立并维护细粒度的 6 大计算机领域知识基线与个人表达规则（包括 L0~L3 分层档位、按档位累加的默认已知词表反选、编程语言与讲解方式偏好、禁用词替换规则及防高估边界），使后续辅导与复习严格基于个人真实能力展开。

## Requirements

### Requirement: 查询定级元数据与累加式默认词表
系统 MUST 提供 `GET /api/profile/metadata` 返回 6 大计算机领域（`code`、`dsa`、`systems`、`network`、`database`、`tooling`）的 L0~L3 定级问卷文案、可选语言、讲解方式选项及默认禁用词规则；并提供 `POST /api/profile/vocab-preview` 根据提交的 6 领域档位返回按档位累加的默认已知词表（L0 为空，L2 自动包含 L1，L3 自动包含 L1 与 L2）。

#### Scenario: 获取完整定级问卷元数据
- **GIVEN** 用户已通过 JWT 鉴权
- **WHEN** 客户端请求 `GET /api/profile/metadata`
- **THEN** 系统返回 HTTP 200，包含全部 6 个领域的名称与 L0~L3 描述、语言选项、3 种讲解方式（`analogy`、`diagram`、`code_trace`）以及系统内置默认禁用词规则列表

#### Scenario: 按档位累加预览默认已知词表
- **GIVEN** 用户已通过 JWT 鉴权
- **WHEN** 客户端向 `POST /api/profile/vocab-preview` 提交 `{"tiers": {"code": "L2", "dsa": "L1", "systems": "L0", "network": "L3", "database": "L1", "tooling": "L1"}}`
- **THEN** 系统返回 HTTP 200，`systems` 词表为空列表，`code` 包含 L1 与 L2 词项，`network` 包含 L1、L2 与 L3 全部词项；若请求包含非法领域代号或非 `L0~L3` 档位则返回 HTTP 400

### Requirement: 保存与重设个人知识基线
系统 MUST 提供 `GET /api/profile/baseline` 查询当前用户的知识基线档案，以及 `PUT /api/profile/baseline` 保存或重新配置 6 领域档位、熟悉语言、讲解偏好、按领域反选的未知词、禁用词规则与防高估边界；保存成功后 `profileInitialized` 变为 `true`，且反选的未知词同步落库为 `unknown` 状态知识点，重设时不得删除或降级用户既有的学习记录与复习卡片。

#### Scenario: 未定级用户查询基线返回未初始化默认结构
- **GIVEN** 新注册用户 `alice` 尚未保存过知识基线
- **WHEN** 客户端携带 `alice` 的有效 JWT 请求 `GET /api/profile/baseline`
- **THEN** 系统返回 HTTP 200（不返回 404），响应体包含 `initialized: false` 及系统默认初始结构（含默认禁用词规则列表）

#### Scenario: 新注册用户首次完成定级保存
- **GIVEN** 新注册用户 `alice` 尚未初始化档案（`profileInitialized: false`）
- **WHEN** 客户端向 `PUT /api/profile/baseline` 提交合法的 6 领域档位、语言、讲解偏好、`uncheckedVocab: {"database": ["事务"]}`、禁用词与防高估边界
- **THEN** 系统返回 HTTP 200 且响应中 `initialized: true`，随后调用 `GET /api/auth/me` 返回 `profileInitialized: true`，且 `alice` 名下生成名称为「事务」、领域含 `database`、状态为 `unknown` 的知识点记录

#### Scenario: 已定级用户重新定级保留既有学习进度
- **GIVEN** 用户已存在 `mastered` 状态的「写时复制」知识点与对应复习卡片
- **WHEN** 用户再次调用 `PUT /api/profile/baseline` 更新领域档位与反选词表（即使词表中包含既有知识点）
- **THEN** 系统更新 `tutor_profiles` 的档位与偏好并返回 HTTP 200，原有非 `unknown` 知识点状态与全部复习卡片均保持不变

#### Scenario: 提交不完整或非法定级参数被拒绝
- **WHEN** 客户端向 `PUT /api/profile/baseline` 提交缺失任一领域档位、非法档位值或非法讲解方式编码的数据
- **THEN** 系统返回 HTTP 400 并说明校验失败原因，不修改数据库中的原有档案

### Requirement: 单领域调档与个人表达规则维护
系统 MUST 提供 `PATCH /api/profile/tier` 单独调整某一领域的档位，以及 `PUT /api/profile/rules` 独立维护禁用词规则（每条含 `bad`、`good`、`except`）与防高估边界列表，便于用户日常随时微调而无需重走完整向导。

#### Scenario: 手动调整单个领域档位
- **GIVEN** 用户已完成定级，当前 `network` 档位为 `L1`
- **WHEN** 客户端向 `PATCH /api/profile/tier` 提交 `{"domain": "network", "tier": "L2"}`
- **THEN** 系统返回 HTTP 200，`network` 档位更新为 `L2`，其余 5 个领域档位、偏好与规则保持不变

#### Scenario: 更新禁用词规则与防高估边界
- **GIVEN** 用户已完成定级
- **WHEN** 客户端向 `PUT /api/profile/rules` 提交新的禁用词规则列表（每条包含非空 `bad` 与 `good` 及可选 `except`）和防高估边界文本列表
- **THEN** 系统持久化保存并返回 HTTP 200，再次请求 `GET /api/profile/baseline` 返回最新保存的规则列表；若某条禁用词缺失 `bad` 或 `good` 则返回 HTTP 400

#### Scenario: 未定级用户直接单点调档或改规则被拒绝
- **GIVEN** 新注册用户尚未完成首次定级（`profileInitialized: false`）
- **WHEN** 客户端直接请求 `PATCH /api/profile/tier` 或 `PUT /api/profile/rules`
- **THEN** 系统返回 HTTP 400 并提示需先完成首次知识基线定级，不写入数据库

### Requirement: 前端定级向导与规则配置界面
前端 `/onboarding` 页面 MUST 根据当前用户的 `profileInitialized` 状态呈现对应视图：未定级用户看到 4 步定级向导（① 6 领域定级 → ② 语言与讲解偏好 → ③ 默认词表卡片墙反选 → ④ 防高估边界与禁用词确认），提交后刷新登录态并提示可开始学习。第 2 步的熟悉语言可多选，选项含预设语言和「尽量少用代码」，也可补充自定义语言；语言可以一个都不选。已定级用户看到管理面板：可直接改单个领域档位、禁用词和防高估边界；熟悉语言、讲解偏好和反选未知词在面板上展示，调整这些项 MUST 重新进入定级向导。

#### Scenario: 新注册用户在页面完成分步定级
- **GIVEN** 新注册用户登录后进入 `/onboarding` 页面且 `profileInitialized` 为 `false`
- **WHEN** 用户依次选择 6 领域档位、勾选语言与讲解方式、在词表卡片墙点选 1 个“其实还不会”的词并提交保存
- **THEN** 前端调用 `PUT /api/profile/baseline` 保存成功，更新本地用户态 `profileInitialized = true`，并切换展示已保存的基线配置概览

#### Scenario: 游客进入页面查看并修改预置基线
- **GIVEN** 访客通过「一键游客体验」登录（`profileInitialized: true`）
- **WHEN** 该游客进入 `/onboarding` 页面，将 `network` 档位改为 `L2` 或新增一条防高估边界并保存
- **THEN** 页面正确回显预置的 6 领域档位、反选词、禁用词与防高估边界，保存后刷新页面仍显示最新修改结果

#### Scenario: 已定级用户在管理面板看到语言但不能就地改语言
- **GIVEN** 已定级用户进入 `/onboarding` 管理面板，档案里的熟悉语言为 `Java`
- **WHEN** 用户查看「语言与讲解偏好」
- **THEN** 面板展示 `Java` 和当前讲解方式，不提供就地改语言的控件；用户需点击「重新走定级向导」才能改熟悉语言

#### Scenario: 未定级用户在其他页面看到定级引导条
- **GIVEN** 新注册用户已登录且 `profileInitialized` 为 `false`
- **WHEN** 用户访问 `/workspace` 等非 `/onboarding` 主框架页面
- **THEN** 顶部展示温和的未定级引导条，点击引导按钮可直接跳转至 `/onboarding` 开始 4 步定级向导；完成定级后该引导条自动消失

### Requirement: 游客知识基线的数据隔离与过期清理
系统 MUST 保证所有 `/api/profile/**` 读写接口严格按当前 JWT 解析出的 `userId` 隔离，游客对个人档位、词表反选、禁用词与边界的任何修改仅影响其自身临时账号，并在游客超过 24 小时过期清理时随 `tutor_profiles` 与 `tutor_knowledge_points` 级联彻底清除。

#### Scenario: 两名游客并发修改基线互不干扰且过期后彻底清除
- **GIVEN** 游客 A 与游客 B 分别通过 `POST /api/auth/guest` 获得独立令牌
- **WHEN** 游客 A 修改自身 `systems` 档位并新增一条防高估边界，随后游客 A 过期并触发清理任务
- **THEN** 游客 B 查询 `GET /api/profile/baseline` 仍保持原始预置档位与边界，不受游客 A 影响；清理任务执行后，游客 A 的 `tutor_profiles` 与反选生成的 `unknown` 知识点均被彻底删除，游客 B 与正式用户档案完好无损
