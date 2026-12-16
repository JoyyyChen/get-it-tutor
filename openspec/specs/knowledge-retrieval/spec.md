# knowledge-retrieval Specification

## Purpose

提供基于 PgVector（`vector` schema）与在线 Embedding 服务的双路知识检索能力：一方面以只读方式维护 5 篇原创 CS 核心原理公共教材用于辅助因果链讲解，另一方面按 `userId` 严格隔离地检索与同步个人知识点向量用于记忆闪回与去重，并在游客过期时彻底清理其向量数据。

## Requirements

### Requirement: 5 篇原创 CS 公共教材的只读幂等入库
系统 MUST 在仓库内置 5 篇项目原创 CS 原理教材，主题涵盖：写时复制、虚拟内存与页表、TCP TIME_WAIT、B+ 树索引与回表、隔离级别与间隙锁/幻读；每篇依据公开一手资料原创编写并在文末注明出处（不粘贴教材或手册原文），系统初始化时将其按语义切块并带有 `source_type = public_kb` 元数据幂等写入 PgVector，且任何用户会话操作均不得修改或删除 `public_kb` 内容。

#### Scenario: 首次初始化与重复启动保持公共教材幂等
- **GIVEN** PgVector 向量库中尚未导入公共教材
- **WHEN** 系统执行公共教材入库初始化，随后再次重启应用触发同一初始化流程
- **THEN** 首次执行后全部 5 篇教材的切块均以 `source_type = public_kb` 写入向量库且不产生重复切块；第二次重启检测到同版本教材已存在时跳过重复写入，向量库中每篇教材切块数量保持一致

#### Scenario: 检索公共教材命中核心因果链
- **GIVEN** 5 篇公共教材已完成入库
- **WHEN** 辅导会话就「Redis BGSAVE 为什么不会瞬间内存翻倍」或「短连接压测出现大量 TIME_WAIT」发起 `public_kb` 检索
- **THEN** 系统仅在 `source_type = public_kb` 范围内返回与对应主题匹配的教材片段，片段内容覆盖关键因果链并可用于辅助分步讲解，且不包含任何用户的私人知识点记录

### Requirement: 个人知识点的按用户隔离检索与生命周期同步
系统 MUST 仅在知识点创建、更新或结案时将其结构化摘要（名称、卡点、关键材料、用户原话、识别信号）以 `source_type = personal_point` 且带 `user_id` 元数据写入或更新至 PgVector，不得把每轮普通聊天消息重复写入向量库；在记忆闪回与卡点去重检索时 MUST 强制附带 `source_type = personal_point` 与当前 `user_id` 过滤条件。

#### Scenario: 检索个人知识点严格隔离不同用户
- **GIVEN** 用户 A 名下存在知识点「TCP TIME_WAIT 与四次挥手」，用户 B 名下不存在该知识点
- **WHEN** 用户 B 发起关于 TIME_WAIT 的新辅导会话并触发个人知识点检索
- **THEN** 系统仅检索 `user_id = B` 的 `personal_point` 向量，返回结果中不包含用户 A 的任何知识点内容

#### Scenario: 同一知识点更新时覆盖旧向量不产生重复条目
- **GIVEN** 用户 A 名下的知识点 P1 已写入个人向量索引
- **WHEN** 用户 A 在重新学习或结案时更新了 P1 的卡点与用户原话
- **THEN** 系统以确定性文档标识更新或替换 P1 对应的 `personal_point` 向量记录，向量库中不会为 P1 累积多份过时副本

### Requirement: 独立游客账号向量数据隔离与过期清理
系统 MUST 保证不同临时游客账号的 `personal_point` 向量彼此完全隔离；当过期游客清理任务删除某个已过期的临时游客账号时，系统 MUST 同步从 PgVector 中彻底删除该游客 `user_id` 下的全部 `personal_point` 向量记录，且不得影响全局只读 `public_kb` 向量、未过期游客向量及正式用户向量。

#### Scenario: 过期游客清理同步删除其个人知识点向量
- **GIVEN** 过期游客 G1 与未过期游客 G2 在 PgVector 中均存在 `source_type = personal_point` 的向量记录，且库中存在 `source_type = public_kb` 的公共教材向量
- **WHEN** 过期游客定时清理任务执行
- **THEN** G1 对应的全部 `personal_point` 向量记录均被彻底删除，而 G2 的 `personal_point` 向量与全部 `public_kb` 向量均保持完好无损
