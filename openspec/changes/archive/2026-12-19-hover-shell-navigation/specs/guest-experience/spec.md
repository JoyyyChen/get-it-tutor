# Spec Delta

## MODIFIED Requirements

### Requirement: 一键创建独立临时游客账号
系统 MUST 在收到 `POST /api/auth/guest` 请求时动态创建一个全新的临时游客账号（用户名形如 `guest_<短随机ID>`，`isGuest: true`，设置 24 小时后过期时间 `expiresAt`）并立即签发 JWT 令牌；每次调用均生成彼此独立的新账号，不复用固定演示账号。

#### Scenario: 前端一键点击进入游客体验
- **GIVEN** 用户打开 `/login` 登录页且未注册账号
- **WHEN** 用户点击页面上醒目的「一键游客体验」按钮，前端调用 `POST /api/auth/guest`
- **THEN** 系统返回 HTTP 200，包含新创建的独立游客用户名（`guest_` 前缀）、`isGuest: true`、`profileInitialized: true`、`expiresAt` 与有效 JWT 令牌，前端保存令牌并直接进入主框架；内容区顶部展示可关闭的说明「当前为临时游客账号（24 小时后自动清理），所有预置学习数据仅对当前会话可见。」，展开导航后的账号区展示按整小时计算的剩余时间

#### Scenario: 两人并发点击一键体验获得独立账号
- **WHEN** 两位访问者几乎同时分别调用 `POST /api/auth/guest`
- **THEN** 系统返回两个不同的 `userId`、不同的 `username` 与不同的 JWT 令牌，且不发生主键或唯一索引冲突

#### Scenario: 同一 IP 短时间高频创建游客触发限流
- **GIVEN** 同一客户端 IP 在 1 分钟内已通过 `POST /api/auth/guest` 成功创建了 10 个临时游客账号
- **WHEN** 该 IP 在同一分钟窗口内再次请求 `POST /api/auth/guest`
- **THEN** 系统返回 HTTP 429 并给出频率超限提示，且不再创建新的游客账号与种子数据
