# 未归档的产品决定

本文件只记录尚未进入 `openspec/specs/` 的产品行为。第 1 次「账号与游客体验」、第 2 次「定级档案」、第 3 次「辅导会话」、第 4 次「知识卡片」和第 5 次「间隔复习」已经归档，行为以 `openspec/specs/` 和当前代码为准。某次变更归档后，删除本文件中对应的那一节。

## 来源与优先级

1. 已归档行为以 `openspec/specs/` 和当前代码为准。
2. 尚未归档的行为以本文件为准。
3. 本文件没有写到的教学法，再读本机技能：
   - `/Users/joychen/.agents/skills/cs-tutoring/SKILL.md`
   - `/Users/joychen/.agents/skills/cs-tutoring-init/SKILL.md`
   - `/Users/joychen/.agents/skills/cs-tutoring-card/SKILL.md`
   - `/Users/joychen/.agents/skills/cs-tutoring-profile/SKILL.md`
   - `/Users/joychen/.agents/skills/cs-tutoring-review/SKILL.md`
4. 这些技能里的 Python 脚本、终端斜杠命令，以及「每轮靠模型自己调脚本推进状态」，不搬进后端。与本文件或 `openspec/config.yaml` 冲突时，以本文件和 `config.yaml` 为准。
5. 产品是 Spring AI 应用，使用 ChatClient、Advisor、SSE、结构化输出和 PgVector。旧仓库 `/Users/joychen/IdeaProjects/get_it_ai_agent` 是练手来源，不作为实现规格。不把其中的通用自主代理、地图搜图，以及每次对话都重复写入向量库的做法带进本仓库。

## 第 6 次变更：个人档案页

- 页面展示 6 个领域的雷达图，以及各掌握状态的数量、卡片数和今日待复习数。
- 这一页不做撤销、合并删除、PDF 导出和评测实验。
