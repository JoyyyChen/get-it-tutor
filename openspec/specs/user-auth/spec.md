# user-auth Specification

## Purpose

提供标准的多用户账号注册、密码登录、无状态 JWT 鉴权、当前用户身份查询与前端未登录拦截能力，确保不同学习者的知识档案、辅导会话与复习卡片严格按用户身份隔离。

## Requirements

### Requirement: 账号注册
系统 MUST 支持新用户通过唯一的用户名与符合强度要求的密码完成注册，并在注册成功后直接签发访问令牌与返回用户基础信息，且不返回密码密文。

#### Scenario: 正常注册新账号
- **GIVEN** 用户名 `alice` 在系统中尚不存在
- **WHEN** 客户端向 `POST /api/auth/register` 提交 `{"username": "alice", "password": "Password123"}`
- **THEN** 系统返回 HTTP 200，响应体包含有效的 JWT `token` 以及用户信息（`id`、`username: "alice"`、`isGuest: false`、`profileInitialized: false`），且响应体不包含 `password` 或 `passwordHash` 字段

#### Scenario: 重复用户名注册被拒绝
- **GIVEN** 用户名 `alice` 已存在
- **WHEN** 客户端再次向 `POST /api/auth/register` 提交 `{"username": "alice", "password": "Password123"}`
- **THEN** 系统返回 HTTP 409，响应体包含明确的错误提示（用户名已被占用），且不创建重复记录

#### Scenario: 用户名或密码格式不合法
- **WHEN** 客户端提交长度小于 3 位或超过 32 位的用户名，或长度小于 6 位的密码
- **THEN** 系统返回 HTTP 400 并说明字段校验失败原因，不写入数据库

### Requirement: 账号密码登录
系统 MUST 校验用户提交的用户名与密码；校验通过时签发 JWT 令牌，校验失败时返回统一的鉴权失败提示而不泄露账号是否存在。

#### Scenario: 使用正确凭据登录
- **GIVEN** 已注册用户 `alice` 的密码为 `Password123`
- **WHEN** 客户端向 `POST /api/auth/login` 提交 `{"username": "alice", "password": "Password123"}`
- **THEN** 系统返回 HTTP 200，包含新的 JWT `token` 以及 `alice` 的用户基础信息（含 `profileInitialized` 状态）

#### Scenario: 密码错误或账号不存在
- **WHEN** 客户端提交不存在的用户名或错误的密码到 `POST /api/auth/login`
- **THEN** 系统返回 HTTP 401，提示“用户名或密码错误”，且两种情况的错误文案保持一致

### Requirement: JWT 鉴权与当前用户查询
系统 MUST 保护所有非公开的 `/api/**` 接口，仅放行 `/api/auth/register`、`/api/auth/login`、`/api/auth/guest` 与 `/api/health`；携带合法 `Authorization: Bearer <token>` 请求 `GET /api/auth/me` 时返回当前用户最新信息。

#### Scenario: 携带有效令牌查询当前用户
- **GIVEN** 用户持有未过期的有效 JWT 令牌
- **WHEN** 客户端携带 `Authorization: Bearer <token>` 请求 `GET /api/auth/me`
- **THEN** 系统返回 HTTP 200，响应体返回与令牌对应用户的 `id`、`username`、`isGuest`、`profileInitialized` 及（若为游客）`expiresAt`

#### Scenario: 未携带令牌或令牌无效/过期访问受保护接口
- **WHEN** 客户端不带 `Authorization` 请求头，或携带被篡改/已过期的令牌请求 `GET /api/auth/me` 或其他受保护 `/api/**` 接口
- **THEN** 系统返回 HTTP 401，不返回任何业务数据

### Requirement: 前端登录态管理与路由守卫
前端应用 MUST 在未登录访问主工作台页面时自动跳转至登录页，在登录/注册成功后持久化令牌并进入主框架，在点击退出登录或收到 401 响应时清除令牌并回到登录页。

#### Scenario: 未登录访问受保护页面触发跳转
- **GIVEN** 浏览器本地存储中不存在有效 JWT 令牌
- **WHEN** 用户直接访问 `/workspace`、`/profile` 或 `/` 根路径
- **THEN** 前端路由守卫将其重定向至 `/login` 登录页

#### Scenario: 用户点击退出登录
- **GIVEN** 用户已登录并处于主框架页面
- **WHEN** 用户展开主导航并点击底部的「退出登录」
- **THEN** 前端清除本地存储的 JWT 令牌与当前用户状态，并立即跳转回 `/login` 页面；主框架不提供标题栏上的「退出登录」

#### Scenario: 令牌失效或游客过期收到 401 自动登出
- **GIVEN** 前端本地保存有旧的 JWT 令牌，但该令牌已过期或对应的临时游客账号已被服务端清理
- **WHEN** 前端向任一受保护接口发起请求并收到 HTTP 401 响应
- **THEN** 前端自动清除本地存储的 JWT 令牌与当前用户状态，并立即重定向至 `/login` 页面
