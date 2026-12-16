# Tasks：账号体系、一键游客体验与项目基础骨架

## 1. 仓库骨架、基础配置与数据库建表

- [x] 1.1 创建根目录 `.gitignore`（排除 `.env`、`target/`、`node_modules/`、`dist/`、IDE 文件）、`.env.example`（含 `DB_URL`、`DB_USERNAME`、`DB_PASSWORD`、`JWT_SECRET`、`DEEPSEEK_API_KEY`、`DASHSCOPE_API_KEY` 占位符）及 `backend/` Maven 工程骨架（Spring Boot 3.5 + Java 21 + MyBatis-Plus + PostgreSQL + `jjwt` + `spring-security-crypto`），验证 `cd backend && mvn -q test-compile` 通过且仓库内不含任何真实密钥。
- [x] 1.2 编写 `backend/src/main/resources/db/schema.sql` 幂等建表脚本（在 `public` schema 下创建 `tutor_users`、`tutor_profiles`、`tutor_knowledge_points`、`tutor_review_cards`、`tutor_study_sessions`、`tutor_session_messages`、`tutor_review_logs`，均带 `ON DELETE CASCADE` 外键）及 `application.yml` 基础配置，编写健康检查接口 `GET /api/health` 与启动冒烟测试，验证 `mvn test -Dtest=HealthCheckTest` 在测试环境下自动建表并返回 HTTP 200。
- [x] 1.3 编写统一响应体 `ApiResponse<T>`、业务异常 `BusinessException`、全局异常处理 `GlobalExceptionHandler` 与通用 MyBatis-Plus 实体/Mapper（`TutorUser`、`TutorProfile`、`TutorKnowledgePoint`、`TutorReviewCard`），验证 `mvn -q test-compile` 通过。

## 2. 标准账号注册、登录与 JWT 鉴权

- [x] 2.1 实现 `JwtUtil`（HMAC-SHA256 签发与解析）、`UserContext`（ThreadLocal 请求级用户上下文）与 `JwtAuthFilter`（放行 `/api/auth/register`、`/api/auth/login`、`/api/auth/guest`、`/api/health`，校验令牌签名并确认用户存在且未过期），编写 `JwtUtilTest` 验证有效令牌解析、过期/篡改令牌拒绝。
- [x] 2.2 实现 `AuthService` 与 `AuthController`（`POST /api/auth/register`、`POST /api/auth/login`、`GET /api/auth/me`），完成用户名长度/唯一性校验、密码长度校验、BCrypt 加密与不返回密码密文约束，编写集成测试 `AuthControllerTest` 覆盖正常注册、重复用户名 409、非法参数 400、正确登录 200、错误凭据统一 401、带有效/无效/无令牌访问 `/api/auth/me`，验证 `mvn test -Dtest=AuthControllerTest` 全部通过。

## 3. 一键游客体验、种子数据克隆与过期清理

- [x] 3.1 实现 `GuestSeedDataFactory` 与 `@Transactional` 的 `GuestExperienceService`（创建 `guest_<短随机ID>` 临时账号、`expiresAt = now + 24h`、克隆 1 份已定级 6 领域档案 + 5 条覆盖 `mastered/learned/parked/blocked` 状态的 CS 知识点 + 3 张正反面卡片 + 至少 2 条到期日不晚于今日的待复习项，并加入每 IP 分钟级创建限流），挂载到 `POST /api/auth/guest`。
- [x] 3.2 实现 `GuestCleanupService`（`@Scheduled` 每小时清理 `is_guest = true AND expires_at < now` 的游客账号，依赖级联删除清理全部子表，并预留单用户向量清理钩子方法），编写集成测试 `GuestExperienceTest` 验证：并发创建两个游客得到不同账号与隔离数据、同 IP 每分钟超过 10 次触发 HTTP 429 限流、克隆后各表记录数与到期复习项数量达标、清理任务彻底删除过期游客及其关联档案/知识点/卡片/会话/消息/复习记录且旧 JWT 访问 `/api/auth/me` 返回 401、未过期游客与正式账号不受影响，验证 `mvn test -Dtest=GuestExperienceTest` 全部通过。

## 4. 前端工程骨架、登录/游客页与主框架

- [x] 4.1 在 `frontend/` 初始化 Vue 3 + Vite + TypeScript + Tailwind CSS + Element Plus + Pinia + Vue Router + Axios 工程，配置本地开发代理 `/api -> http://localhost:8080`，验证 `cd frontend && npm install && npm run build` 成功产出 `dist/`。
- [x] 4.2 实现 `useAuthStore`、Axios 请求/响应拦截器（自动附带 `Bearer` 令牌、捕获 401 自动清令牌跳 `/login`）与路由守卫（未登录访问受保护页面自动重定向 `/login`），构建极简浅色风格 `/login` 页面（支持登录/注册切换与醒目的「一键游客体验」按钮）与主框架布局（侧边导航：辅导工作台、知识卡片、间隔复习、定级与规则、个人档案 + 顶栏退出登录 + 游客临时账号 24 小时清理提示条），验证 `cd frontend && npm run type-check && npm run build` 通过。

## 5. Docker Compose、Nginx 部署包与端到端联调

- [x] 5.1 编写 `deploy/backend.Dockerfile`、`deploy/frontend.Dockerfile`、`deploy/nginx.conf`（SPA `try_files` + `/api/` 同域反代 + SSE `proxy_buffering off` / `proxy_read_timeout 300s`）与 `deploy/docker-compose.yml`（环境变量全部来自 `.env`），验证 `docker compose -f deploy/docker-compose.yml config` 语法校验通过。
- [x] 5.2 本地启动前后端进行端到端验收：依次验证注册登录、一键点击「游客体验」进入主框架并显示游客提示条、新开无痕窗口再点「游客体验」获得不同 `guest_` 用户名、点击退出登录回到 `/login`、未登录直接访问 `/workspace` 重定向 `/login`，以及 `mvn test` 全量绿灯。

## Workflow follow-up

- 审核通过并全部勾完任务后，执行 OpenSpec 归档（`openspec-archive-change`），将 `user-auth` 与 `guest-experience` 规格合并进 `openspec/specs/` 并提交 Git。
