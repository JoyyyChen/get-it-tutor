# Design：冷启动定级档案与个人表达规则

## Context

动机与范围见 `proposal.md`。第 1 次变更已在 `public` schema 建好 `tutor_profiles` 与 `tutor_knowledge_points` 表（JSONB 字段均已就位，无需变更 DDL），并完成了 `JwtAuthFilter`、`UserContext`、`ApiResponse`、`GuestSeedDataFactory` 与前端 `/onboarding` 路由骨架。本次变更完全属于确定性 CRUD 与基线计算层，零大模型调用。

## Goals / Non-Goals

**Goals:**
- 建立后端统一的 6 领域元信息、累加式默认词表与默认禁用词规则目录，作为第 2 次变更和后续第 3 次变更（`TutorContextAdvisor`）的单一事实来源。
- 统一 `tutor_profiles` 各 JSONB 字段的标准结构，并同步对齐 `GuestSeedDataFactory` 预置数据。
- 在 `PUT /api/profile/baseline` 中以事务方式持久化档案并将反选词同步为 `unknown` 知识点，严格保护既有学习进度与复习卡片。
- 提供可分步引导、也可事后直接微调的 `/onboarding` 前端页面。

**Non-Goals:**
- 不修改 PostgreSQL DDL（复用现有 `tutor_profiles` 与 `tutor_knowledge_points` 表结构）。
- 不接入 Spring AI、DeepSeek、DashScope 或 PgVector。
- 不实现个人档案全景统计、ECharts 雷达图与知识点删除/合并（第 6 次变更负责）。

## Decisions

### 1. 内置静态目录（`DefaultVocabCatalog`）
- **决策**：在 `backend/src/main/resources/catalog/default-vocab.json` 存放 6 大领域（`code`、`dsa`、`systems`、`network`、`database`、`tooling`）的 L1~L3 词表，在 `DefaultVocabCatalog`（Spring `@Component`）启动时加载为不可变内存结构，同时维护：
  - 6 领域的中文名、涵盖主题与 L0~L3 定级描述文案；
  - 预设编程语言选项（`Python`、`Java`、`C / C++`、`JavaScript / TypeScript`、`Go`、`Rust`、`尽量少用代码`）及支持用户补充自定义语言；
  - 3 种标准讲解方式（`analogy` 生活场景类比、`diagram` 示意图/流程图、`code_trace` 极简代码推演）；
  - 系统默认禁用词规则列表（如「钉住 -> 固定」「喂给 -> 传给」「驱逐 -> 清理掉/淘汰」「心智负担 -> 要记的东西多」「颗粒度 -> 细致程度｜例外：锁粒度」等）。
- **累加规则**：`L0 -> []`、`L1 -> L1`、`L2 -> L1 + L2`、`L3 -> L1 + L2 + L3`（按原顺序去重）。
- **替代方案**：把静态词表放进数据库单独建表。未选用，因为词表与问卷属于随版本演进的系统元数据，放 classpath JSON 零额外表维护成本且单测直接可读。

### 2. `tutor_profiles` JSONB 标准数据结构与游客种子对齐
- **决策**：明确 `tutor_profiles` 6 个 JSONB 列的标准结构：
  - `tiers_json`: `{"code":"L2","dsa":"L2","systems":"L1","network":"L1","database":"L2","tooling":"L2"}`（6 个 key 必须齐全，值限定 `L0|L1|L2|L3`）
  - `languages_json`: `["Java", "Python"]`
  - `scaffolds_json`: `["analogy", "diagram", "code_trace"]`（值限定这 3 个标准代号，至少选 1 项）
  - `unchecked_vocab_json`: `{"systems": ["内存"], "network": ["HTTP"]}`（按领域分组的词表列表）
  - `banned_words_json`: `[{"bad": "颗粒度", "good": "细致程度", "except": "粒度（如锁粒度）"}]`
  - `boundaries_json`: `["会写 SQL CRUD 不等于理解 InnoDB 间隙锁与 MVCC"]`
- **对齐动作**：仅同步更新 `GuestSeedDataFactory.buildSeedProfile(Long userId)` 输出上述标准结构（其中反选词从游客对应档位的真实默认词表中选取），不向 `buildSeedKnowledgePoints` 额外追加新行，确保游客打开 `/onboarding` 页面与正式用户拥有完全一致的渲染和编辑体验，同时保持既有 `GuestExperienceTest` 的 5 条种子知识点断言无需改动即可通过。

### 3. 反选词同步为 `unknown` 知识点的幂等与防降级策略
- **决策**：在 `@Transactional` 的 `ProfileService.saveBaseline(userId, req)` 中：
  1. 严格校验 6 个领域键齐全、档位属于 `L0~L3`、讲解方式属于合法枚举、禁用词每条具备非空 `bad` 与 `good`；若某领域档位为 `L0`，自动忽略并清空该领域的 `uncheckedVocab`；
  2. 记录更新前旧的 `uncheckedVocab` 词集，Upsert `tutor_profiles`，置 `initialized = true`，更新 `updated_at`；
  3. 遍历本次 `uncheckedVocab` 中的 `(domain, term)`，按 `(userId, name = term)` 查询 `tutor_knowledge_points`：
     - 不存在 → 插入一条新记录：`status = "unknown"`、`domainsJson = [domain]`、`box = 1`；
     - 已存在且 `status == "unknown"` → 若 `domainsJson` 不含该 `domain` 则追加并更新；
     - 已存在且 `status != "unknown"`（如 `mastered`/`learned`/`parked`/`blocked`/`in_progress`）→ **跳过，绝不覆盖或降级**，确保重设基线不会破坏已有学习进度与卡片；
  4. 对于“此前在旧 `uncheckedVocab` 中、但本次重新定级已取消反选”的词，若其在 `tutor_knowledge_points` 中仍仅为 `status == "unknown"` 占位记录，则删除该 `unknown` 占位行；对任何非 `unknown` 状态记录严格只读不改。

### 4. REST API 契约（均复用 `JwtAuthFilter` + `UserContext`）
- `GET /api/profile/metadata`：返回问卷 6 领域定义、语言选项、讲解方式选项、默认禁用词规则。
- `POST /api/profile/vocab-preview`：入参 `{"tiers": {...}}`，返回按档位累加的 `{ "domains": { "code": [...], ... } }`。
- `GET /api/profile/baseline`：按 `UserContext.getUserId()` 查询；若尚未存在档案行，返回 `initialized: false` 及系统默认空/推荐初值（含默认禁用词规则），不返回 404，方便前端直接渲染向导。
- `PUT /api/profile/baseline`：完整保存或重新配置基线，返回保存后的最新基线对象。
- `PATCH /api/profile/tier`：入参 `{"domain": "network", "tier": "L2"}`，要求用户已完成初始化（未初始化返回 400），仅更新指定领域档位。
- `PUT /api/profile/rules`：入参 `{"bannedWords": [...], "boundaries": [...]}`，要求用户已完成初始化，校验并覆盖保存规则列表。

### 5. 前端 `/onboarding` 视图双模式与状态联动
- **决策**：`OnboardingView.vue` 加载时并行请求 `GET /api/profile/metadata` 与 `GET /api/profile/baseline`：
  - **向导模式**（`!baseline.initialized` 或用户点击「重新定级」）：使用 4 步进度条（① 6 领域 L0~L3 卡片单选 → ② 熟悉语言与讲解方式多选 → ③ 调用 `vocab-preview` 渲染默认词表卡片墙，点击某词即切换“其实还不会”反选态 → ④ 增删防高估边界与禁用词并提交）。提交成功后调用 `authStore.setProfileInitialized(true)`（或 `fetchMe()`）同步更新全局状态并切换至管理面板。
  - **管理面板模式**（`baseline.initialized === true`）：按区块展示 6 领域当前档位（支持单项直接下拉改档并调 `PATCH /api/profile/tier`）、语言与讲解偏好、反选未知词标签、可增删的禁用词规则表与防高估边界列表（调 `PUT /api/profile/rules`），右上角提供「重新走定级向导」按钮（提示“原有学习记录和卡片会全部保留”）。
  - 在主布局 `MainLayout.vue` 顶栏中，若 `!authStore.user?.profileInitialized` 且当前不在 `/onboarding`，显示一条温和的引导条「尚未完成能力定级，去完成 2 分钟定级让讲解更贴合你」，点击直达 `/onboarding`。

## Risks / Trade-offs

- **[Risk] `GuestSeedDataFactory` 修改 JSON 结构可能影响第 1 次变更的 `GuestExperienceTest`** → Mitigation：检查并确保 `GuestExperienceTest` 断言兼容且全量 `mvn test` 绿灯。
- **[Risk] 用户在管理面板调高单领域档位（如从 L0 调到 L2）时不会自动弹出词表反选** → Mitigation：在单领域调档成功提示中附带温和提示“如需核对新档位默认词表，可点击重新定级”，保持单点调档的轻量快捷。
- **[Risk] 后端单元测试使用 H2（PostgreSQL 模式）验证 JSONB 字段与 `tutor_knowledge_points` 同步** → Mitigation：复用现有 `JsonbStringTypeHandler` 与 `application-test.yml` 配置，保证 H2 与真实 PostgreSQL 行为一致。

## Migration Plan

无需执行数据库表结构变更，直接复用第 1 次变更创建的 `tutor_profiles` 与 `tutor_knowledge_points` 表；若开发库已有旧格式游客数据，将在 24 小时后自动过期清理或可直接重新点击「一键游客体验」验证。
