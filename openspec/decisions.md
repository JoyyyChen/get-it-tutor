# 未归档的产品决定

本文件只记录尚未进入 `openspec/specs/` 的产品行为。第 1 次「账号与游客体验」、第 2 次「定级档案」和第 3 次「辅导会话」已经归档，行为以 `openspec/specs/` 和当前代码为准。某次变更归档后，删除本文件中对应的那一节。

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

## 第 4 次变更：知识卡片

- 只给「新学会」或「已掌握」的知识点做卡。一个知识点一张。
- 先给出预览，用户确认后再保存。该知识点已经有卡时，更新原卡。
- 图优先使用 Mermaid。解析失败时显示纯文本。
- 背面的用户原话和纠正取自知识点记录。

## 第 5 次变更：间隔复习

- 复习间隔是 1、3、7、16、35、90 天。
- 看板分为急需巩固、到期和按领域汇总。
- 第一阶只出场景题，不展示背面。第二阶只展示关键图和原来的误区。第三阶展示完整背面，用几句话带过因果链，再请用户复述。
- 每完成一项立即保存。结果分为答对、看了提示才想起、遗忘。重讲后仍不能复述，则记为卡住。

## 第 6 次变更：个人档案页

- 页面展示 6 个领域的雷达图，以及各掌握状态的数量、卡片数和今日待复习数。
- 这一页不做撤销、合并删除、PDF 导出和评测实验。
