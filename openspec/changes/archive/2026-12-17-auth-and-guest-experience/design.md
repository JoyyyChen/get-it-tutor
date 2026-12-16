# Design：账号体系、一键游客体验与项目基础骨架

## Context

动机与范围见 `proposal.md`。本设计需要同时满足以下工程约束：
- 全新独立仓库 `/Users/joychen/IdeaProjects/get-it-tutor`，采用 `backend/` + `frontend/` + `deploy/` Monorepo 结构。
- 复用已有阿里云 RDS PostgreSQL 实例的 `public` schema（当前数据库账号无 `CREATE SCHEMA` 权限），且可能与其他实验表共存，因此业务表名必须具备明确前缀避免冲突，并采用幂等建表脚本。
- 本次变更不仅要交付账号与游客体验，还要一次性定好贯穿第一阶段六次变更的数据库基础模型、统一响应格式、认证上下文与 SSE 友好型 Nginx 部署配置，避免后续变更反复返工。

## Goals / Non-Goals

**Goals:**
- 建立可直接编译运行与容器化部署的 `backend/`、`frontend/`、`deploy/` 工程骨架。
- 完成 `public` schema 核心业务表建表脚本，支撑本次游客种子数据克隆及后续 5 次变更平滑扩展。
- 实现无状态 JWT 鉴权、BCrypt 密码加密、统一错误响应与请求级 `UserContext`。
- 实现事务化独立游客克隆（含动态相对到期日，保证任何一天点开都有今日待复习项）与定时级联清理。
- 提供登录/注册/一键游客体验页面，以及登录后带导航栏与游客倒计时提示的主框架。

**Non-Goals:**
- 本次不引入 Spring AI 模型依赖调用逻辑、不创建或写入 `vector` schema 向量表（第 3 次变更「辅导会话」接入）。
- 不引入 Redis；第一阶段保持单机无状态 JWT + PostgreSQL 极简架构，降低 2C4G 服务器运维成本。
- 不实现 OAuth、邮箱验证或 RBAC 权限管理。

## Decisions

### 1. Monorepo 结构与后端分包
- **决策**：仓库根目录下划分 `backend/`（Maven 工程，包名 `com.joychen.getittutor`）、`frontend/`（Vite + Vue 3 工程）、`deploy/`（`docker-compose.yml`、`nginx.conf`、`backend.Dockerfile`、`frontend.Dockerfile`），根目录放 `.gitignore` 与 `.env.example`。
- **后端分层**：`config/`、`common/`（`ApiResponse`、`BusinessException`、`GlobalExceptionHandler`）、`security/`（`JwtUtil`、`JwtAuthFilter`、`UserContext`）、`entity/`、`mapper/`、`service/`、`controller/`、`dto/`。
- **替代方案**：前后端拆两个仓库。未选用，因为单人开发与毕业设计交付中，Monorepo 便于 OpenSpec 规格与前后端代码同步提交及一键 Docker Compose 部署。

### 2. PostgreSQL 表命名与初始化策略
- **决策**：全部业务表建在 `public` schema，统一使用 `tutor_` 前缀，避免与云数据库现有表冲突；建表脚本放在 `backend/src/main/resources/db/schema.sql`，全部使用 `CREATE TABLE IF NOT EXISTS` 并通过外键 `ON DELETE CASCADE` 关联 `tutor_users(id)`：
  - `tutor_users`：`id (BIGSERIAL PK)`、`username (UNIQUE)`、`password_hash`、`is_guest (BOOLEAN)`、`expires_at (TIMESTAMPTZ)`、`created_at`
  - `tutor_profiles`：`user_id (PK, FK -> tutor_users)`、`initialized (BOOLEAN)`、`tiers_json (JSONB)`、`languages_json (JSONB)`、`scaffolds_json (JSONB)`、`unchecked_vocab_json (JSONB)`、`banned_words_json (JSONB)`、`boundaries_json (JSONB)`、`updated_at`
  - `tutor_knowledge_points`：`id (BIGSERIAL PK)`、`user_id (FK -> tutor_users)`、`name`、`domains_json (JSONB)`、`status`（`unknown/in_progress/parked/blocked/learned/mastered`）、`evidence`、`sticking_point`、`user_words`、`ai_note`、`key_material_json (JSONB)`、`signals_json (JSONB)`、`breakpoint`、`stuck_reason`、`blocked_by`、`box (INT)`、`learned_at (DATE)`、`next_review_date (DATE)`、`last_review_result`、`created_at`、`updated_at`
  - `tutor_review_cards`：`id (BIGSERIAL PK)`、`user_id (FK -> tutor_users)`、`primary_point_id (FK -> tutor_knowledge_points)`、`related_point_ids_json (JSONB)`、`slug`、`title`、`front`、`back_json (JSONB)`、`created_at`、`updated_at`
  - `tutor_study_sessions`：`id (BIGSERIAL PK)`、`user_id (FK -> tutor_users)`、`point_id (FK -> tutor_knowledge_points NULLABLE)`、`phase`、`question`、`context_json (JSONB)`、`status`、`created_at`、`updated_at`
  - `tutor_session_messages`：`id (BIGSERIAL PK)`、`session_id (FK -> tutor_study_sessions)`、`user_id (FK -> tutor_users)`、`role`、`content`、`created_at`
  - `tutor_review_logs`：`id (BIGSERIAL PK)`、`user_id (FK -> tutor_users)`、`point_id (FK -> tutor_knowledge_points)`、`result`（`solid/rusty/forgotten`）、`via`、`note`、`reviewed_at`
- **理由**：在 `public` schema 使用幂等 `schema.sql`（Spring Boot `spring.sql.init.mode: always`）不要求 `CREATE SCHEMA` 权限，且为后续 5 次变更提前稳固了主键与级联删除关系。
- **替代方案**：Flyway。Flyway 在复用已有非空云库时需要额外处理 baseline 与历史表权限，且第 1 阶段表结构已完全清晰，幂等 SQL 脚本更轻便可靠（后续字段增量可通过独立迁移 SQL 维护）。

### 3. 鉴权方案：轻量 JWT Filter + 数据库存活校验
- **决策**：使用 `jjwt`（HMAC-SHA256，密钥由 `JWT_SECRET` 环境变量注入）签发令牌（包含 `sub=userId`、`username`、`isGuest`、`exp`），密码使用 Spring Security Crypto 的 `BCryptPasswordEncoder`（仅引 `spring-security-crypto` 或最小依赖，不引入整套基于 Session 的表单登录拦截链）。自定义 `JwtAuthFilter` 校验 `Authorization: Bearer <token>`，解析出 `userId` 并从数据库确认用户仍然存在且未过期，通过后写入 `UserContext`（请求结束 `finally` 清理）。
- **理由**：当定时任务清理掉过期游客后，该游客旧 JWT 再次请求时会因查无用户或 `expiresAt < now` 立即返回 `401`，满足 spec 中对过期游客令牌失效的要求，而无需额外引入 Redis 黑名单。
- **`profileInitialized` 口径**：正式账号注册时不预插 `tutor_profiles` 记录；`register`、`login`、`me` 查询 `profileInitialized` 时统一判定「存在对应 `tutor_profiles` 行且 `initialized = true`」，无记录时返回 `false`。
- **替代方案**：纯 JWT 无查库校验。未选用，因为清理过期游客后旧令牌在 `exp` 到期前仍可能通过校验。

### 4. 独立游客克隆与种子数据策略
- **决策**：`POST /api/auth/guest` 调用 `@Transactional` 的 `GuestExperienceService.createGuestWithSeedData()`：
  1. 生成 `guest_<8位随机小写字母数字>`（冲突时重试），设置 `is_guest = true`、`expires_at = now + 24h`，写入 `tutor_users`；
  2. 写入已定级的 `tutor_profiles`（`initialized = true`，例如 `code/dsa/database/tooling = L2`、`systems/network = L1`，带默认语言、讲解偏好、1~2 个反选未知词、默认禁用词表与防高估边界）；
  3. 写入 5 条典型 CS 种子知识点（覆盖 `mastered`、`learned`、`parked`、`blocked` 4 种状态，如「写时复制」「TCP TIME_WAIT」「MySQL 间隙锁与幻读」「虚拟内存与页表」「B+ 树索引与回表」），其中至少 2 条将 `next_review_date` 动态设为 `LocalDate.now()` 或 `LocalDate.now().minusDays(1)`；
  4. 为已学会/已掌握的 3 条知识点写入对应的正反面 `tutor_review_cards`（含场景题、因果链、Mermaid/ASCII 图、误区对比与同类题信号）。
- **清理机制**：`@Scheduled(cron = "0 0 * * * *")` 每小时扫描并执行 `DELETE FROM tutor_users WHERE is_guest = TRUE AND expires_at < NOW()`，利用外键 `ON DELETE CASCADE` 原子清理所有子表记录；同时在服务层预留 `onUserDeleted(Long userId)` 扩展点，供第 3 次变更接入 PgVector `personal_point` 向量清理。

### 5. 前端登录态与主框架骨架
- **决策**：Vue 3 + Pinia (`useAuthStore`) 管理 `token` 与 `user`（持久化到 `localStorage`）；Axios 请求拦截器自动附带 `Authorization: Bearer <token>`，响应拦截器捕获 `401` 自动登出并跳转 `/login`。主框架采用极简浅色侧边栏布局（工作台 `/workspace`、知识卡片 `/cards`、间隔复习 `/review`、定级与规则 `/onboarding`、个人档案 `/profile`），顶部在 `isGuest === true` 时展示温和的临时游客提醒条与剩余有效时间。

### 6. Nginx 与 Docker Compose 部署设计
- **决策**：`deploy/nginx.conf` 提供静态资源托管（SPA `try_files $uri $uri/ /index.html`）与 `/api/` 同域反代至 `backend:8080`，提前开启 `proxy_http_version 1.1`、`proxy_set_header Connection ""`、`proxy_buffering off`、`proxy_cache off`、`proxy_read_timeout 300s`，为第 3 次变更的 SSE 流式辅导扫清代理缓冲障碍。

## Risks / Trade-offs

- **[Risk] 阿里云 RDS `public` schema 与旧项目表共存导致命名或权限问题** → Mitigation：所有表统一带 `tutor_` 前缀，全部用 `CREATE TABLE IF NOT EXISTS`，且本地单元测试使用 H2（PostgreSQL 模式）或测试库验证，不依赖 `CREATE SCHEMA`。
- **[Risk] `POST /api/auth/guest` 被恶意高频刷接口塞满数据库** → Mitigation：在 `GuestExperienceService` 上加简单的基于内存的每 IP 分钟级限流（如每分钟最多创建 10 个游客账号），配合每小时定时清理兜底。
- **[Risk] 后续第 3 次变更引入 PgVector 后，删除过期游客若忘记删向量会残留脏数据** → Mitigation：本次就在 `GuestCleanupService` 中抽取独立的单用户清理方法并明确预留向量清理钩子，第 3 次变更直接挂载。

## Migration Plan

1. 准备 `.env`（从 `.env.example` 复制并填入 PostgreSQL 连接串与 `JWT_SECRET`）。
2. 启动后端服务，自动执行 `schema.sql` 在 `public` schema 幂等创建 7 张 `tutor_*` 表。
3. 回滚策略：本次为全新独立仓库与独立前缀表，若需清理仅需 `DROP TABLE IF EXISTS tutor_review_logs, tutor_session_messages, tutor_study_sessions, tutor_review_cards, tutor_knowledge_points, tutor_profiles, tutor_users;`。
