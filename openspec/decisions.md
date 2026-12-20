# 未归档的产品决定

当前没有未归档的产品决定。第一阶段（MVP）的六次变更已于 2026-12-17 归档；2026-12-19 又归档了学习者 Markdown 阅读渲染和悬停主框架导航。当前共 8 次变更已归档，行为以 `openspec/specs/` 和当前代码为准。

## 来源与优先级

1. 已归档行为以 `openspec/specs/` 和当前代码为准。
2. 只有尚未进入 `openspec/specs/` 的新产品决定才写在本文件中；起草或实现相关变更前先读本文件，与 `openspec/specs/` 冲突时以规格为准并先问用户。
3. 本文件没有写到的教学法，参考用户技能 `cs-tutoring`、`cs-tutoring-init`、`cs-tutoring-card`、`cs-tutoring-profile`、`cs-tutoring-review`；这些技能里的 Python 脚本、终端斜杠命令和「每轮靠模型自己调脚本推进状态」不搬进后端。
4. 产品是 Spring AI 应用，使用 ChatClient、Advisor、SSE、结构化输出和 PgVector。旧仓库 `get_it_ai_agent` 仅作练手来源，不作为实现规格；不把其中的通用自主代理、地图搜图以及每次对话都重复写入向量库的做法带进本仓库。
