# Tasks

## 1. 图标栏与悬停展开

- [x] 1.1 只改 `frontend/src/layouts/MainLayout.vue`：主导航改为文档流中全高 64px 的占位，内部侧栏绝对定位，收起 64px、展开 240px，并用隐藏溢出裁切名称。GT 和五个图标固定在 64px 槽内，展开时文字出现在槽右侧，图标不横移。五个入口的路径、名称和图标含义不变，当前页仍用浅蓝底。删掉白色标题栏和只为它服务的页面标题计算，删掉底部「MVP Stage 1 · 记忆驱动学习」。登录页不改。验证：运行 `npm --prefix frontend run type-check`，通过；并在 `MainLayout.vue` 中确认不再渲染标题栏上的当前页名称。
- [x] 1.2 按 `design.md` 决策 2 和 3 接上输入。只在 `(hover: hover) and (pointer: fine)` 时用指针展开；指针离开后，只有焦点也不在导航内才从那一帧收回。不满足该媒体查询时不启用悬停，改为点 GT 或非链接区域展开，点层外或点导航项收回；焦点在导航内时同样保持展开。收回未完成时，指针或焦点再次进入立即改回展开。宽度过渡约 150 毫秒，并在 200 毫秒内完成；系统要求减少动效时过渡时长为 0。不加入图钉，不把展开状态写入本机存储。展开层高于主列普通内容，不改 Element Plus 抽屉和对话框的层叠。验证：运行 `npm --prefix frontend run type-check`，通过。

## 2. 底部账号区与剩余整小时

- [x] 2.1 新增 `frontend/src/layouts/guestRemainLabel.ts`，导出不依赖 Vue 的 `guestRemainLabel(expiresAt, now)`，规则与 `design.md` 决策 4 一致。另写 `frontend/scripts/check-guest-remain-label.ts`，用带 `.ts` 后缀的相对路径导入该函数。把用户名、游客或正式账号标记、「退出登录」放到导航底部，展开时的剩余文案调用这个函数。收起时只显示用户图标，游客加一颗不进入无障碍名称的琥珀色小点；展开时左对齐显示用户名、标记和退出。`current-username` 留在用户名上，`logout-btn` 留在退出按钮上。退出仍清除登录态并进入 `/login`。正式账号不显示剩余时间。主框架挂载期间每 60 秒用当前时间重算，卸载时停止。验证：运行 `node --experimental-strip-types frontend/scripts/check-guest-remain-label.ts`，断言覆盖距今 19 小时 18 分、刚好 60 分、59 分、已过期、无法解析、没有到期时间，且输出里没有「分钟」；再运行 `npm --prefix frontend run type-check`，两者都通过。

## 3. 可关闭的临时账号说明

- [x] 3.1 游客说明仍放在内容列最上方，并保留 `guest-banner`。文案改为「当前为临时游客账号（24 小时后自动清理），所有预置学习数据仅对当前会话可见。」，去掉说明条上的用户名和剩余时间。关闭控件的无障碍名称是「关闭临时账号提示」。关闭后把 `git.guestBannerDismissed.<userId>` 写成 `1`；同一游客刷新或在主框架内换页不再显示，另一个游客用户 id 仍显示，正式账号不显示。存储写入失败时，本次查看先隐藏说明条。未定级引导条的条件、文案、`onboarding-guide-banner`、`go-onboarding-btn` 和完成后自行消失的行为保持不变，并仍排在说明条下面。验证：运行 `npm --prefix frontend run type-check`，通过。

## 4. 集成核对

- [x] 4.1 运行 `npm --prefix frontend run type-check && npm --prefix frontend run build`，两者都通过。运行 `openspec validate hover-shell-navigation --type change --strict`，通过。运行 `mvn -f backend/pom.xml test`，确认本次未改后端的情况下仍全部通过。
- [x] 4.2 在已启动的前端（端口 5173，接口代理到 8080）上核对。游客：图标栏占 64px，内容左缘在栏右侧；没有白色标题栏，也没有图钉；刷新后仍是收起状态。说明条文案与规格一致。指针移入后 240px 层盖住内容且内容左缘不动，移到名称上不收回；焦点不在导航内时，移出从那一帧开始收回，并在 200 毫秒内回到 64px；收回未完成时再移入，层立即重新展开。把窗口缩到 1024px 以下再悬停，内容左缘仍不动。展开后账号区有用户名、「游客」和「退出登录」，剩余文案与当前 `expiresAt` 交给 `guestRemainLabel` 的结果一致，且没有分钟。收起时文档里仍能找到五个中文名称。关闭说明时网络面板没有新的接口请求，刷新后说明不再出现，剩余时间还在。再开一个新的游客账号，说明条重新出现。五个入口都能从收起的图标进入，当前页为浅蓝底。在 `/cards` 打开预览抽屉后再悬停导航，抽屉仍在展开层之上并可操作。从展开的导航退出后回到 `/login`，登录页没有这套导航。另用尚未定级的正式账号：没有琥珀色小点、没有剩余时间、没有临时账号说明；不在 `/onboarding` 时引导条仍在内容区顶部，点击「去完成定级」进入 `/onboarding`。验证：上述观察都成立。同一轮再用浏览器开发工具核对三件事：开启减少动效后，移入和移出都在那一帧切换；模拟不能悬停或非精细指针时，点 GT 展开，点层外收回，点导航项进入对应页面并收回；焦点留在「退出登录」上时把指针移出，导航保持展开。完成说明里写明这三项的实际结果。

## Workflow follow-up

- 用户验收并且任务全部勾完后，再归档本变更，把 `app-shell` 合并进 `openspec/specs/`，并同步 `guest-experience` 与 `user-auth` 的增量。
- 归档前不提交；只有用户明确要求时才提交。
