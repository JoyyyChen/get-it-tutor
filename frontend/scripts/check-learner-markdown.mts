import { JSDOM } from 'jsdom'
import { learnerFenceSources, renderLearnerMarkdown } from '../src/markdown/renderLearnerMarkdown.ts'

const dom = new JSDOM('<!DOCTYPE html><html><body></body></html>')
globalThis.window = dom.window
globalThis.document = dom.window.document

const failures: string[] = []

function assert(condition: unknown, message: string): void {
  if (!condition) throw new Error(message)
}

function check(name: string, fn: () => void) {
  try {
    fn()
    console.log(`ok ${name}`)
  } catch (error) {
    const message = error instanceof Error ? error.message : String(error)
    failures.push(`${name}: ${message}`)
    console.error(`FAIL ${name}: ${message}`)
  }
}

function mount(html: string) {
  const container = dom.window.document.createElement('div')
  container.innerHTML = html
  return container
}

function assertNoExecutable(html: string) {
  const container = mount(html)
  assert(container.querySelector('script, img, iframe, svg, object, embed') === null, `出现了可执行或可加载标签: ${html}`)
  for (const element of container.querySelectorAll('*')) {
    for (const attr of element.attributes) {
      assert(!attr.name.toLowerCase().startsWith('on'), `出现了事件属性 ${attr.name}: ${html}`)
    }
  }
}

function assertNoJavascriptHref(html: string) {
  const container = mount(html)
  for (const anchor of container.querySelectorAll('a')) {
    const href = anchor.getAttribute('href') ?? ''
    const compact = href.replace(/\s+/g, '')
    let decoded = compact
    try {
      decoded = decodeURIComponent(compact)
    } catch {
      decoded = compact
    }
    assert(!/^javascript:/i.test(compact) && !/^javascript:/i.test(decoded), `javascript 链接仍可导航: ${href}`)
  }
  assert(!/href\s*=\s*["']\s*javascript:/i.test(html), `结果里有 javascript href: ${html}`)
}

check('未闭合加粗', () => {
  const html = renderLearnerMarkdown('**生')
  assert(html.includes('*'), `星号不见了: ${html}`)
  assert(!html.includes('<strong') && !html.includes('</strong'), `未闭合加粗变成了 strong: ${html}`)
  assert(mount(html).querySelector('strong') === null, `未闭合加粗出现了 strong 元素: ${html}`)
})

check('单个未闭合反引号', () => {
  const html = renderLearnerMarkdown('文字`未闭合')
  assert(html.includes('`'), `反引号没有按文字留下: ${html}`)
  assert(mount(html).textContent?.includes('文字`未闭合'), `文字被改写: ${html}`)
})

check('闭合加粗', () => {
  const html = renderLearnerMarkdown('**生鲜、进口货、定制加工**')
  const strong = mount(html).querySelector('strong')
  assert(strong?.textContent === '生鲜、进口货、定制加工', `加粗文字不对: ${html}`)
  assert(!html.includes('**'), `成对星号还在: ${html}`)
})

check('斜体', () => {
  const html = renderLearnerMarkdown('*斜体*')
  const em = mount(html).querySelector('em')
  assert(em?.textContent === '斜体', `斜体文字不对: ${html}`)
  assert(!html.includes('*'), `单星号还在: ${html}`)
})

check('未结束围栏', () => {
  const html = renderLearnerMarkdown('```js\nconst a = 1\nconst b = 2')
  const container = mount(html)
  assert(container.querySelector('.lm-code') !== null, `没有代码面板: ${html}`)
  assert(container.querySelector('.lm-code-scroll') !== null, `面板不能横向滚动: ${html}`)
  assert(container.querySelector('.lm-code-lang')?.textContent === 'js', `语言名不对: ${html}`)
  const numbers = [...container.querySelectorAll('.lm-ln')].map((node) => node.textContent)
  assert(numbers.join(',') === '1,2', `多行围栏行号不对: ${numbers.join(',')} ${html}`)
  assert(!html.includes('```'), `围栏字符还在: ${html}`)
})

check('单行围栏没有行号', () => {
  const html = renderLearnerMarkdown('```js\nconst a = 1\n```')
  const container = mount(html)
  assert(container.querySelector('.lm-code') !== null, `单行围栏没有代码面板: ${html}`)
  assert(container.querySelector('.lm-ln') === null, `单行围栏不该有行号: ${html}`)
  assert(!html.includes('```'), `围栏字符还在: ${html}`)
})

check('脚本和 onerror 图片', () => {
  const html = renderLearnerMarkdown('<script>alert(1)</script>\n\n<img src="https://example.com/x.png" onerror="alert(1)">')
  assertNoExecutable(html)
  assert(mount(html).textContent?.includes('alert(1)'), `原文没有按文字留下: ${html}`)
})

check('Markdown 图片', () => {
  const html = renderLearnerMarkdown('![替代文字](https://example.com/a.png)')
  assertNoExecutable(html)
  assert(!html.includes('https://example.com/a.png'), `图片地址仍可请求: ${html}`)
  assert(mount(html).querySelector('a') === null, `图片变成了链接: ${html}`)
  assert(mount(html).textContent?.includes('替代文字'), `替代文字不见了: ${html}`)

  const emptyAlt = renderLearnerMarkdown('![](https://example.com/secret.png)')
  assert(!emptyAlt.includes('https://example.com/secret.png'), `空替代文字仍露出地址: ${emptyAlt}`)
  assert(mount(emptyAlt).querySelector('img, a') === null, `空替代文字仍生成了标签: ${emptyAlt}`)
})

check('javascript 链接', () => {
  const html = renderLearnerMarkdown('[点我](javascript:alert(1))')
  assertNoJavascriptHref(html)
  assertNoExecutable(html)

  const encoded = renderLearnerMarkdown('[点我](javascript%3Aalert(1))')
  assertNoJavascriptHref(encoded)
  assert(mount(encoded).querySelector('a') === null, `编码后的 javascript 链接仍可导航: ${encoded}`)
})

check('只有 http 和 https 在新标签打开', () => {
  const https = renderLearnerMarkdown('[文档](https://example.com/a)')
  const httpsAnchor = mount(https).querySelector('a')
  assert(httpsAnchor?.getAttribute('href') === 'https://example.com/a', `https 链接不对: ${https}`)
  assert(httpsAnchor?.getAttribute('target') === '_blank', `https 链接没有新标签: ${https}`)
  const rel = httpsAnchor?.getAttribute('rel') ?? ''
  assert(rel.includes('noopener') && rel.includes('noreferrer'), `https 链接 rel 不对: ${https}`)

  const http = renderLearnerMarkdown('[文档](http://example.com/a)')
  assert(mount(http).querySelector('a')?.getAttribute('href') === 'http://example.com/a', `http 链接不对: ${http}`)

  for (const source of ['[邮](mailto:a@b.c)', '[文件](ftp://example.com/a)', '[相对](/cards)', '看 https://example.com/bare 即可']) {
    const html = renderLearnerMarkdown(source)
    assert(mount(html).querySelector('a') === null, `不该变成链接: ${source} => ${html}`)
  }
})

check('围栏默认不换行，复制文本不含行号和围栏反引号', () => {
  const aligned = 'MySQL        → InnoDB ' + 'column '.repeat(12).trimEnd()
  const next = 'PostgreSQL   → heap'
  const body = `${aligned}\n${next}\n`
  const source = ['```js', 'const a = 1', '```', '', '```sql', aligned, next, '```'].join('\n')
  const html = renderLearnerMarkdown(source)
  const container = mount(html)
  assert(!html.includes('lm-code--wrap'), `默认结果带了换行样式: ${html}`)
  assert(!html.includes('pre-wrap'), `默认结果带了换行样式: ${html}`)
  assert(!/style\s*=/i.test(html), `默认结果带了内联样式: ${html}`)
  assert(!html.includes('learner-code-wrap') && !html.includes('learner-code-copy'), `渲染结果含有换行或复制按钮: ${html}`)
  assert(!/<button\b/i.test(html), `渲染结果输出了按钮: ${html}`)
  assert(!/\son[a-z]+\s*=/i.test(html), `渲染结果输出了事件属性: ${html}`)
  assert(container.querySelector('.lm-code--wrap, button') === null, `默认面板被挂上了换行或按钮: ${html}`)
  const lines = [...container.querySelectorAll('.lm-src')].map((node) => node.textContent)
  assert(lines[0] === aligned, `空格对齐行没有保持一行: ${JSON.stringify(lines[0])}`)
  assert(!lines[0]?.includes('\n'), `空格对齐行被拆开: ${JSON.stringify(lines[0])}`)
  assert(lines[0]?.includes('MySQL        →'), `空格对齐被折叠: ${JSON.stringify(lines[0])}`)
  const copies = learnerFenceSources(source)
  assert(copies.length === 2, `围栏数量不对: ${JSON.stringify(copies)}`)
  assert(copies[0] === 'const a = 1\n', `第一块原文不对: ${JSON.stringify(copies[0])}`)
  assert(copies[1] === body, `复制文本与代码原文不一致: ${JSON.stringify(copies[1])}`)
  assert(!copies[1].includes('```'), `复制文本含有围栏反引号: ${JSON.stringify(copies[1])}`)
  assert(!copies[1].includes('sql'), `复制文本含有语言名: ${JSON.stringify(copies[1])}`)
  assert(
    !copies[1].split('\n').some((line, index) => line.startsWith(`${index + 1} `) || line.startsWith(`${index + 1}\t`)),
    `复制文本含有行号: ${JSON.stringify(copies[1])}`
  )
})

check('行内模式没有换行开关和复制按钮', () => {
  const source = ['侧栏 `main`', '', '```sql', 'MySQL        → InnoDB', 'PostgreSQL   → heap', '```'].join('\n')
  const html = renderLearnerMarkdown(source, { inline: true })
  const container = mount(html)
  assert(!html.includes('learner-code-wrap') && !html.includes('learner-code-copy'), `行内模式出现了按钮 id: ${html}`)
  assert(!/<button\b/i.test(html), `行内模式输出了按钮: ${html}`)
  assert(container.querySelector('.lm-code, .lm-code--wrap, button') === null, `行内模式出现了代码面板或按钮: ${html}`)
  assert(!html.includes('```'), `行内模式留下了围栏字符: ${html}`)
})

check('行内模式不输出 pre 和 table', () => {
  const source = ['# **生鲜**', '', '```js', 'const a = 1', 'const b = 2', '```', '', '| a | b |', '| --- | --- |', '| 1 | 2 |'].join('\n')
  const html = renderLearnerMarkdown(source, { inline: true })
  const container = mount(html)
  assert(container.querySelector('pre, table, h1, h2, div') === null, `行内模式出现了块级标签: ${html}`)
  assert(!/<pre/i.test(html) && !/<table/i.test(html), `行内模式输出了 pre 或 table: ${html}`)
  assert(container.querySelector('strong')?.textContent === '生鲜', `行内加粗不对: ${html}`)
  assert(!html.includes('#') && !html.includes('**') && !html.includes('```'), `行内模式留下了标记: ${html}`)
  assert(container.querySelector('code') !== null, `围栏没有收成行内代码: ${html}`)
  const text = container.textContent ?? ''
  assert(text.includes('a') && text.includes('b') && text.includes('1') && text.includes('2'), `表格没有按阅读顺序留下: ${html}`)
})

if (failures.length > 0) {
  console.error(`\n${failures.length} 项断言失败`)
  process.exit(1)
}

console.log('\n全部断言通过')
