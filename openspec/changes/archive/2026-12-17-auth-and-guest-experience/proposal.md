# Proposal：账号体系、一键游客体验与项目基础骨架

## Why

`get-it-tutor` 需要面向多用户长期部署上线（同时用于简历线上演示与本科毕设答辩）。如果没有稳定的多用户鉴权与独立的一键游客体验机制，面试官和答辩评委既不愿手动注册账号，也可能在共用演示账号时互相污染数据。作为第一阶段（MVP）六次变更中的第 1 次，本变更同时建立前后端 Monorepo 骨架、核心业务表初始化脚本与一键部署配置，为后续五次业务变更打下统一底座。

## What Changes

- 建立 `get-it-tutor` 仓库骨架：`backend/`（Spring Boot 3.5 + Java 21 + MyBatis-Plus + PostgreSQL）、`frontend/`（Vue 3 + Vite + TypeScript + Tailwind CSS + Element Plus）与 `deploy/`（Docker Compose + Nginx + `.env.example`）。
- 初始化 PostgreSQL `public` schema 的 7 张 `tutor_` 前缀基础业务表 DDL（`tutor_users`、`tutor_profiles`、`tutor_knowledge_points`、`tutor_review_cards`、`tutor_study_sessions`、`tutor_session_messages`、`tutor_review_logs`，满足游客种子数据克隆及后续变更平滑演进）。
- 实现标准账号注册、登录、JWT 无状态鉴权、当前用户信息查询与前端登录态拦截。
- 实现一键「游客体验账号」：每次点击动态派生独立临时游客账号（`guest_<短随机ID>`），立即克隆一份完整的预置 CS 学习种子数据（已定级画像、覆盖 `mastered/learned/parked/blocked` 状态的知识点、正反面复习卡片及今日到期复习项），并提供定时清理超过 24 小时的过期游客数据任务。
- 提供前端登录/注册/一键体验页，以及登录后的极简浅色主框架（侧边导航与占位路由，便于后续五次变更逐页接入）。

## Capabilities

### New Capabilities

- `user-auth`: 标准用户注册、密码登录、JWT 签发与校验、未登录拦截、当前登录用户查询与退出登录。
- `guest-experience`: 一键创建独立临时游客账号、原子化克隆预置 CS 学习种子数据、游客账号间严格的数据隔离，以及定时自动清理过期游客账号及其全部关联数据。

### Modified Capabilities

（无，本项目尚无既有长期规格。）

## 范围之外（不做什么）

- **不做** 6 领域定级问卷、默认词表反选、禁用词与防高估边界的交互式编辑（留待第 2 次变更「定级档案」）。
- **不做** 苏格拉底式分步辅导对话、Spring AI 模型接入、SSE 流式输出与双路 PgVector 检索（留待第 3 次变更「辅导会话」）。
- **不做** 知识卡片的 AI 生成、编辑与 Mermaid 渲染（留待第 4 次变更「知识卡片」；本次仅在数据库中克隆静态种子卡片供后续展示）。
- **不做** 莱特纳 6 盒复习看板与三阶渐进唤醒交互（留待第 5 次变更「间隔复习」）。
- **不做** 个人档案雷达图与学习统计页（留待第 6 次变更「个人档案页」）。
- **不做** 第三方 OAuth 登录、找回密码邮件、权限角色分级（RBAC）或管理员后台。
- **不做** 第二阶段功能（PDF 导出、操作撤销 Undo、自动化对比评测实验）。

## Impact

- **新增目录与工程**：`backend/`、`frontend/`、`deploy/`、根目录 `.gitignore` 与 `.env.example`。
- **数据库影响**：在 PostgreSQL `public` schema 创建 7 张 `tutor_` 前缀基础表（`tutor_users`、`tutor_profiles`、`tutor_knowledge_points`、`tutor_review_cards`、`tutor_study_sessions`、`tutor_session_messages`、`tutor_review_logs`），不触碰 `vector` schema，不执行 `CREATE SCHEMA`。
- **新增后端接口**：`POST /api/auth/register`、`POST /api/auth/login`、`POST /api/auth/guest`、`GET /api/auth/me`、`GET /api/health`。
- **部署影响**：新增 `deploy/docker-compose.yml` 与 `deploy/nginx.conf`（配置 `/api` 反代及 SSE 所需的 `proxy_buffering off`）。
