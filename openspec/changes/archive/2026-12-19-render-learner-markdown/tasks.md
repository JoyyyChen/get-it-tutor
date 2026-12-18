# Tasks

## 1. 共用渲染函数

- [x] 1.1 在 `frontend` 安装 `markdown-it`、`dompurify`（依赖）和 `jsdom`（仅开发依赖）。使用带自带类型的 markdown-it 15 与 DOMPurify 3，不另装 `@types`，也不安装 `@tailwindcss/typography`。验证：在仓库根目录执行 `npm --prefix frontend ls markdown-it dompurify jsdom --depth=0`，三条都能解析出版本，且 `jsdom` 出现在 devDependencies。
- [x] 1.2 新增 `frontend/src/markdown/renderLearnerMarkdown.ts`，按 `design.md` 实现块级与行内两种输出，以及同一份消毒白名单：关闭原始 HTML、自动链接和排版替换，单换行保留为换行；图片只留下替代文字，不生成 `img` 或可点击链接；只允许 `http`/`https` 链接在新标签打开；围栏面板含内边距、横向滚动，多行才有行号。新增 `frontend/scripts/check-learner-markdown.mts`，相对引用该函数，覆盖 `design.md` 第 7 节列出的断言（未闭合 `**生`、单个未闭合反引号、闭合后的「生鲜、进口货、定制加工」、`*斜体*`、未结束围栏、脚本与 `onerror` 图片、Markdown 图片、`javascript:` 链接、行内模式不输出 `pre`/`table`）。验证：在仓库根目录执行 `node --experimental-strip-types frontend/scripts/check-learner-markdown.mts` 退出码为 0，再执行 `npm --prefix frontend run type-check` 通过。

## 2. 阅读组件

- [x] 2.1 新增 `frontend/src/components/markdown/LearnerMarkdown.vue`。块级根节点为 `div`，行内根节点为 `span`，根上带 `data-testid="learner-markdown"`。默认色调使用现有浅色正文；`inverse` 只把用户气泡里的行内代码和代码面板改成浅底深字。单个普通段落不额外加间距，多个段落、标题和列表再拉开间距，列表有缩进。渲染结果只用于显示，不写回调用方的字符串。验证：执行 `npm --prefix frontend run type-check` 通过，并确认组件样式写在本组件内，没有新增全局 prose 插件。

## 3. 工作台阅读区

- [x] 3.1 在 `frontend/src/views/WorkspaceView.vue` 接入组件，不改 `streamExplainApi` 的分片累积方式。已落库助手消息用块级默认色调；已落库和流式期间尚未落库的用户消息用块级 `inverse`；`streamingText` 非空时每个分片都把累积全文交给同一个块级组件，为空时仍显示原来的思考提示。侧栏「近期辅导会话」的问题标题用行内模式，保留现有两行截断。状态标签、计数、阶段名、知识点名称、断点和示例问题保持文本插值。验证：执行 `npm --prefix frontend run type-check`。浏览器以游客进入 `/workspace`，用含 `**生鲜、进口货、定制加工**`、行内代码 `` `main` ``，再加一行围栏或一行 GFM 表格的问题发起会话：侧栏标题里「生鲜」为加粗，且不出现代码面板或表格网格；进入分步讲解后发送同一句，流式期间蓝色气泡已是加粗和浅底代码色块，刷新后仍一致。Stub 助手气泡不报错；半截 `**生` 的断言已由 1.2 覆盖。
- [x] 3.2 把块级渲染接到 `FlashbackPanel.vue` 的卡点、每一条关键材料、用户原话、AI 纠正；`DiagnosePanel.vue` 的全貌说明和每一条已学知识关联提示；复选框选项只用行内模式。`QuizPanel.vue` 的题目、判分反馈、答对要点、遗漏要点、用户原话、AI 纠正用块级渲染。卡点补充框、测验作答框、阶段名、状态标签和按钮保持源码。名称、盒子号和日期留在组件外。闪回四段和卡点全貌的接入以代码和 `type-check` 为准。Stub 默认文案没有 Markdown 标记，本次不改 Stub；浏览器不要求这两处当场看到加粗。验证：执行 `npm --prefix frontend run type-check`。浏览器在小测验提交含 `**生鲜、进口货、定制加工**` 的作答：作答框仍能看到星号，下方已保存原话显示为加粗；卡点补充框输入星号时不变成加粗。

## 4. 知识卡片阅读区

- [x] 4.1 在 `frontend/src/views/CardsView.vue` 用块级组件渲染正面、标准说法、因果链的每一步、常见误区、实际情况、每一条识别信号、用户原话和 AI 纠正。步骤序号和「暂无」提示留在组件外。列表标题和阅读页顶部标题用行内模式，保留原来的截断和字号。识别信号的外层由 `span` 改成 `div`，仍用现在的浅色小色块，纯文本不要变成整张新卡片。不把 `diagram` 交给 Markdown 组件，继续使用现有 `MermaidDiagram`。验证：执行 `npm --prefix frontend run type-check`。浏览器打开一张已有卡片：纯文本字段的换行与现在一致；把标题改成含 `**生鲜**` 的卡片后，列表和页头标题为加粗且不出现表格或代码面板。
- [x] 4.2 在 `frontend/src/components/cards/CardPreviewDrawer.vue` 保持标题和正反面编辑框为源码。在正面、标准说法、常见误区、实际情况的编辑框下方各放一块阅读渲染，测试 id 分别为 `preview-front-render`、`preview-standard-render`、`preview-misconception-render`、`preview-reality-render`。因果链和识别信号继续调用现有 `splitLines`，再逐条渲染，测试 id 为 `preview-causal-render`、`preview-signals-render`。标题框下不渲染。草稿列表中 `card.title` 那一行改用行内模式，保留原来的字号和单行截断；`primaryPointName` 仍用文本插值。关键图只保留现有 `MermaidDiagram`，不修改 `MermaidDiagram.vue`。只读的用户原话和 AI 纠正改为块级渲染。确认保存仍提交编辑框里的原文，请求体不加入 `userWords`、`aiNote` 或 HTML。验证：执行 `npm --prefix frontend run type-check`。浏览器在抽屉把标准说法改成 `**生鲜、进口货、定制加工**`：框内仍有星号，`preview-standard-render` 为加粗；保存并刷新后阅读页同样加粗，再次打开编辑框仍是带星号的原文。草稿列表标题原文为 `# **生鲜**` 时，「生鲜」为加粗，看不到 `#` 和星号，不出现代码面板或表格。把关键图改成非法 Mermaid：仍降级为等宽原文，保存不被阻断；改回合法 Mermaid 后仍出图。

## 5. 间隔复习阅读区

- [x] 5.1 在 `frontend/src/views/ReviewView.vue` 把急需巩固和到期列表中的卡片标题改成行内渲染，状态、盒子、间隔、日期和计数保持源码。在 `frontend/src/components/review/ReviewRunnerPanel.vue` 不要改 `showHint`、`showBack` 和 `current.feedback` 的现有条件，也不要去掉第二阶里的 `MermaidDiagram`。只把这些条件里已经出现的字符串换成块级渲染：第一阶尚未完成时渲染正面；答偏后渲染接口已经返回的反馈和要点；第二阶渲染误区；完成或进入第三阶后渲染完整背面；重讲引导仍只在第三阶且尚未完成时出现。顶部卡片标题用行内模式。关键图继续走 `MermaidDiagram`。作答框、阶段名、结果横幅里的盒子和日期保持源码。识别信号的外层由 `el-tag` 改成与卡片阅读页相同的 `div` 小色块，纯文本时不要变成大卡片。验证：执行 `npm --prefix frontend run type-check`。浏览器从一张含 `**生鲜、进口货、定制加工**` 的卡片进入复习：第一阶正面为加粗且看不到背面；第二阶仍能看到关键图，误区按块级渲染；解锁到第三阶后标准说法同样加粗；看板标题不被代码面板撑开。

## 6. 跨页面回归

- [x] 6.1 确认本次 diff 没有后端、数据库、提示词和 Stub 文案改动。验证：`git diff --name-only` 与未跟踪文件里不出现 `backend/`；执行 `mvn -f backend/pom.xml test`，既有测试全部通过。这只说明离线测试未回退，不代表真实 PostgreSQL 或线上模型已联调。
- [x] 6.2 执行 `npm --prefix frontend run type-check`、`npm --prefix frontend run build` 和 `openspec validate render-learner-markdown --type change --strict`，三者都通过。再执行一次 `node --experimental-strip-types frontend/scripts/check-learner-markdown.mts`，确认接入页面后断言仍退出码为 0。
- [x] 6.3 浏览器按下面的路径做一次跨页冒烟，并记下实际操作和结果：在卡片预览的正面输入 `<script>alert(1)</script>` 和带 `onerror` 的图片标签，确认没有对话框、框下渲染不发图片请求；侧栏会话标题、状态标签和今日待复习计数在正文含表格或围栏时不被撑开；刷新 `/workspace`、`/cards`、`/review` 后，同一句 `**生鲜、进口货、定制加工**` 仍是加粗。若某步因为没有对应阶段数据而没走到，写明没走到，不要写成已验证。

## 7. 围栏面板的换行开关和复制

- [x] 7.1 在 `frontend/src/markdown/renderLearnerMarkdown.ts` 增加按出现顺序返回围栏代码原文的纯函数。原文等于围栏内部文本，不含开闭围栏行、语言名和行号。块级 HTML 仍不包含按钮或事件属性，默认面板不带换行样式。扩展 `frontend/scripts/check-learner-markdown.mts`：一段超长且含空格对齐的围栏，默认结果不带换行样式；该围栏的复制文本与代码原文一致，且不含行号和围栏反引号。行内模式结果不包含换行开关和复制按钮。验证：在仓库根目录执行 `node --experimental-strip-types frontend/scripts/check-learner-markdown.mts`，退出码为 0；再执行 `npm --prefix frontend run type-check`。
- [x] 7.2 在 `frontend/src/components/markdown/LearnerMarkdown.vue` 的块级代码面板标题栏右侧加入换行开关和复制按钮，测试 id 分别为 `learner-code-wrap` 和 `learner-code-copy`。凡是块级模式已经画出的代码面板都挂这两个按钮。换行只切换该面板样式，默认不换行；复制使用浏览器剪贴板写入 7.1 的原文。剪贴板失败时该面板给出可见提示，不把失败交给渲染异常退路，也不修改 `source`。行内模式不渲染这两个按钮。不新增高亮依赖，不改 `MermaidDiagram.vue`。验证：执行 `npm --prefix frontend run type-check`。浏览器打开一块含多行围栏的块级阅读区：默认超长行只在面板内横向滚动，空格对齐的「MySQL → …」保持一行；点击换行开关后在面板内换行，再点恢复横向滚动；点击复制后剪贴板为不含行号和围栏符的原文，消息或编辑框里的 Markdown 不变。若剪贴板被拒绝，确认该面板出现失败提示且正文没有变成解析错误。再看侧栏会话标题、卡点复选框、卡片列表标题、阅读页标题、复习看板标题、复习工作台顶部标题和预览草稿列表的 `card.title`，确认没有这两个按钮。用户蓝色气泡上的代码面板仍是浅底深字。

## Workflow follow-up

- 用户对照规格验收通过之前不归档。
- 归档前再确认任务全部勾完、`openspec validate` 通过、后端测试与前端检查通过。
- 不自动 `git commit` 或 `git push`；只有用户明确要求时才提交。
