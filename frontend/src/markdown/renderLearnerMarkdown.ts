import createDOMPurify from 'dompurify'
import type { Config } from 'dompurify'
import MarkdownIt from 'markdown-it'
import type { Env, Token } from 'markdown-it'

const md = new MarkdownIt({
  html: false,
  linkify: false,
  typographer: false,
  breaks: true
})

const ALLOWED_TAGS = [
  'p',
  'br',
  'strong',
  'em',
  's',
  'del',
  'code',
  'pre',
  'ul',
  'ol',
  'li',
  'h1',
  'h2',
  'h3',
  'h4',
  'h5',
  'h6',
  'table',
  'thead',
  'tbody',
  'tr',
  'th',
  'td',
  'a',
  'blockquote',
  'hr',
  'div',
  'span'
]

const SANITIZE_CONFIG: Config = {
  ALLOWED_TAGS,
  ALLOWED_ATTR: ['href', 'target', 'rel', 'class'],
  ALLOW_DATA_ATTR: false,
  ALLOW_ARIA_ATTR: false,
  ALLOW_UNKNOWN_PROTOCOLS: false
}

const LANGUAGE_NAME = /^[A-Za-z0-9_+.#-]{1,32}$/

export interface LearnerMarkdownOptions {
  inline?: boolean
}

function escapeHtml(value: string): string {
  return md.utils.escapeHtml(value)
}

function isHttpUrl(href: string): boolean {
  const value = href.trim()
  if (!/^https?:\/\//i.test(value)) return false
  try {
    const url = new URL(value)
    return url.protocol === 'http:' || url.protocol === 'https:'
  } catch {
    return false
  }
}

function languageName(info: string): string {
  const first = info.trim().split(/\s+/)[0] ?? ''
  return LANGUAGE_NAME.test(first) ? first : ''
}

function codeLines(content: string): string[] {
  const body = content.endsWith('\n') ? content.slice(0, -1) : content
  if (body.length === 0) return []
  return body.split('\n')
}

function renderCodePanel(content: string, info: string): string {
  const lang = languageName(info)
  const lines = codeLines(content)
  const langHtml = lang ? `<div class="lm-code-lang">${escapeHtml(lang)}</div>` : ''
  const body =
    lines.length > 1
      ? lines
          .map((line, index) => {
            const number = index + 1
            return `<span class="lm-line"><span class="lm-ln">${number}</span><span class="lm-src">${escapeHtml(line)}</span></span>`
          })
          .join('')
      : escapeHtml(lines[0] ?? '')
  return `<div class="lm-code">${langHtml}<div class="lm-code-scroll"><pre class="lm-pre"><code>${body}</code></pre></div></div>`
}

function linkStack(env: Env | undefined): boolean[] | null {
  if (!env) return null
  if (!Array.isArray(env.linkSafe)) {
    env.linkSafe = []
  }
  return env.linkSafe as boolean[]
}

md.renderer.rules.image = (tokens, idx) => {
  const token = tokens[idx]
  if (!token?.content) return ''
  return escapeHtml(token.content)
}

md.renderer.rules.fence = (tokens, idx) => {
  const token = tokens[idx]
  if (!token) return ''
  return renderCodePanel(token.content, token.info)
}

md.renderer.rules.code_block = (tokens, idx) => {
  const token = tokens[idx]
  if (!token) return ''
  return renderCodePanel(token.content, token.info)
}

md.renderer.rules.link_open = (tokens, idx, options, env, self) => {
  const token = tokens[idx]
  const stack = linkStack(env)
  if (!token || !stack) return ''
  const href = token.attrGet('href')
  const safe = isHttpUrl(href == null ? '' : String(href))
  stack.push(safe)
  if (!safe) return ''
  token.attrSet('target', '_blank')
  token.attrSet('rel', 'noopener noreferrer')
  return self.renderToken(tokens, idx, options)
}

md.renderer.rules.link_close = (tokens, idx, options, env, self) => {
  const stack = linkStack(env)
  const safe = stack?.pop() ?? false
  if (!safe) return ''
  return self.renderToken(tokens, idx, options)
}

md.renderer.rules.table_open = () => '<div class="lm-table-scroll"><table>'
md.renderer.rules.table_close = () => '</table></div>'

function collapseFence(content: string): string {
  const body = content.endsWith('\n') ? content.slice(0, -1) : content
  return body.replace(/\n/g, ' ')
}

function pushSpace(parts: string[]) {
  if (parts.length === 0) return
  const last = parts[parts.length - 1] ?? ''
  if (!/\s$/.test(last)) parts.push(' ')
}

function renderInlineTokens(tokens: Token[], parts: string[]) {
  for (const token of tokens) {
    switch (token.type) {
      case 'inline':
        if (token.children) renderInlineTokens(token.children, parts)
        break
      case 'text':
        parts.push(escapeHtml(token.content))
        break
      case 'softbreak':
      case 'hardbreak':
        pushSpace(parts)
        break
      case 'strong_open':
        parts.push('<strong>')
        break
      case 'strong_close':
        parts.push('</strong>')
        break
      case 'em_open':
        parts.push('<em>')
        break
      case 'em_close':
        parts.push('</em>')
        break
      case 'code_inline':
        parts.push(`<code>${escapeHtml(token.content)}</code>`)
        break
      case 'fence':
      case 'code_block':
        pushSpace(parts)
        parts.push(`<code>${escapeHtml(collapseFence(token.content))}</code>`)
        break
      case 'image':
        if (token.content) parts.push(escapeHtml(token.content))
        break
      case 'html_inline':
      case 'html_block':
        parts.push(escapeHtml(token.content))
        break
      case 'paragraph_open':
      case 'heading_open':
      case 'blockquote_open':
      case 'list_item_open':
      case 'th_open':
      case 'td_open':
      case 'hr':
        pushSpace(parts)
        break
      default:
        break
    }
  }
}

function renderInline(source: string): string {
  const parts: string[] = []
  renderInlineTokens(md.parse(source, {}), parts)
  return parts.join('').trim()
}

function renderBlock(source: string): string {
  return md.render(source, {})
}

let purifyWindow: Window | null = null
let purifyInstance: ReturnType<typeof createDOMPurify> | null = null

function sanitize(html: string): string {
  const root = globalThis.window
  if (!root?.document) {
    throw new Error('渲染需要 window')
  }
  if (!purifyInstance || purifyWindow !== root) {
    const created = createDOMPurify(root)
    if (!created.isSupported) {
      throw new Error('当前环境不能消毒 HTML')
    }
    purifyWindow = root
    purifyInstance = created
  }
  return purifyInstance.sanitize(html, SANITIZE_CONFIG)
}

export function renderLearnerMarkdown(source: string, options?: LearnerMarkdownOptions): string {
  try {
    const html = options?.inline ? renderInline(source) : renderBlock(source)
    return sanitize(html)
  } catch {
    return escapeHtml(source)
  }
}

/** 按文档顺序返回每个代码面板的内部原文。围栏不含开闭围栏行和语言名；缩进代码块同样返回面板正文，便于和块级面板一一对应。不附加行号。 */
export function learnerFenceSources(source: string): string[] {
  const sources: string[] = []
  for (const token of md.parse(source, {})) {
    if (token.type === 'fence' || token.type === 'code_block') {
      sources.push(token.content)
    }
  }
  return sources
}
