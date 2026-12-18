<script setup lang="ts">
import { computed, onMounted, onUpdated, ref } from 'vue'
import { learnerFenceSources, renderLearnerMarkdown } from '@/markdown/renderLearnerMarkdown'

const props = withDefaults(
  defineProps<{
    source: string
    inline?: boolean
    inverse?: boolean
  }>(),
  {
    inline: false,
    inverse: false
  }
)

const root = ref<HTMLElement | null>(null)
const html = computed(() => renderLearnerMarkdown(props.source, { inline: props.inline }))

const WRAP_ICON =
  '<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" width="15" height="15" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M3 6h18"/><path d="M3 12h15a3 3 0 1 1 0 6h-4"/><path d="m13 15-3 3 3 3"/><path d="M3 18h7"/></svg>'
const COPY_ICON =
  '<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" width="15" height="15" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><rect width="14" height="14" x="8" y="8" rx="2" ry="2"/><path d="M4 16c-1.1 0-2-.9-2-2V4c0-1.1.9-2 2-2h10c1.1 0 2 .9 2 2"/></svg>'

function setFeedback(panel: HTMLElement, message: string, kind: 'ok' | 'err' | 'clear') {
  const feedback = panel.querySelector<HTMLElement>('.lm-code-feedback')
  if (!feedback) return
  if (kind === 'clear' || message === '') {
    feedback.classList.remove('is-visible')
    feedback.textContent = ''
    delete feedback.dataset.kind
    return
  }
  feedback.dataset.kind = kind
  feedback.textContent = message
  feedback.classList.add('is-visible')
}

async function copyPanelSource(panel: HTMLElement, text: string | undefined) {
  const stamp = String(Date.now())
  panel.dataset.copyStamp = stamp
  try {
    if (typeof text !== 'string' || !navigator.clipboard?.writeText) {
      setFeedback(panel, '复制失败', 'err')
      return
    }
    await navigator.clipboard.writeText(text)
    if (!panel.isConnected || panel.dataset.copyStamp !== stamp) return
    setFeedback(panel, '已复制', 'ok')
    window.setTimeout(() => {
      if (!panel.isConnected || panel.dataset.copyStamp !== stamp) return
      const feedback = panel.querySelector<HTMLElement>('.lm-code-feedback')
      if (feedback?.dataset.kind === 'ok') setFeedback(panel, '', 'clear')
    }, 1600)
  } catch {
    // 剪贴板失败只留在这块面板上，不能走渲染函数的转义退路，也不改 source。
    if (!panel.isConnected || panel.dataset.copyStamp !== stamp) return
    setFeedback(panel, '复制失败', 'err')
  }
}

function mountCodeBar(panel: HTMLElement, text: string | undefined) {
  const bar = document.createElement('div')
  bar.className = 'lm-code-bar'

  const existingLang = panel.firstElementChild?.classList.contains('lm-code-lang')
    ? (panel.firstElementChild as HTMLElement)
    : null
  if (existingLang) {
    bar.append(existingLang)
  } else {
    const lang = document.createElement('span')
    lang.className = 'lm-code-lang'
    bar.append(lang)
  }

  const actions = document.createElement('div')
  actions.className = 'lm-code-actions'

  const wrap = document.createElement('button')
  wrap.type = 'button'
  wrap.className = 'lm-code-btn'
  wrap.dataset.testid = 'learner-code-wrap'
  wrap.setAttribute('aria-pressed', 'false')
  wrap.setAttribute('aria-label', '切换自动换行')
  wrap.title = '自动换行'
  wrap.innerHTML = WRAP_ICON
  wrap.addEventListener('click', (event) => {
    event.preventDefault()
    event.stopPropagation()
    const enabled = panel.classList.toggle('lm-code--wrap')
    wrap.setAttribute('aria-pressed', enabled ? 'true' : 'false')
    wrap.title = enabled ? '取消自动换行' : '自动换行'
    wrap.setAttribute('aria-label', enabled ? '取消自动换行' : '切换自动换行')
  })

  const copy = document.createElement('button')
  copy.type = 'button'
  copy.className = 'lm-code-btn'
  copy.dataset.testid = 'learner-code-copy'
  copy.setAttribute('aria-label', '复制代码')
  copy.title = '复制代码'
  copy.innerHTML = COPY_ICON
  copy.addEventListener('click', (event) => {
    event.preventDefault()
    event.stopPropagation()
    void copyPanelSource(panel, text)
  })

  const feedback = document.createElement('span')
  feedback.className = 'lm-code-feedback'
  feedback.setAttribute('role', 'status')
  feedback.setAttribute('aria-live', 'polite')

  actions.append(wrap, copy, feedback)
  bar.append(actions)
  panel.insertBefore(bar, panel.firstChild)
}

function attachCodePanels() {
  const host = root.value
  if (!host || props.inline) return
  let sources: string[] = []
  try {
    sources = learnerFenceSources(props.source)
  } catch {
    sources = []
  }
  host.querySelectorAll<HTMLElement>('.lm-code').forEach((panel, index) => {
    if (panel.firstElementChild?.classList.contains('lm-code-bar')) return
    mountCodeBar(panel, sources[index])
  })
}

onMounted(attachCodePanels)
onUpdated(attachCodePanels)
</script>

<template>
  <component
    :is="inline ? 'span' : 'div'"
    ref="root"
    data-testid="learner-markdown"
    class="learner-markdown"
    :class="{
      'learner-markdown--inline': inline,
      'learner-markdown--inverse': inverse
    }"
    v-html="html"
  />
</template>

<style scoped>
.learner-markdown {
  max-width: 100%;
  min-width: 0;
  white-space: normal;
  overflow-wrap: break-word;
}

.learner-markdown--inline {
  min-width: 0;
}

.learner-markdown :deep(p),
.learner-markdown :deep(ul),
.learner-markdown :deep(ol),
.learner-markdown :deep(blockquote),
.learner-markdown :deep(h1),
.learner-markdown :deep(h2),
.learner-markdown :deep(h3),
.learner-markdown :deep(h4),
.learner-markdown :deep(h5),
.learner-markdown :deep(h6) {
  margin: 0;
}

.learner-markdown :deep(p + p),
.learner-markdown :deep(ul),
.learner-markdown :deep(ol),
.learner-markdown :deep(blockquote),
.learner-markdown :deep(.lm-code),
.learner-markdown :deep(.lm-table-scroll) {
  margin-top: 0.75rem;
  margin-bottom: 0.75rem;
}

.learner-markdown :deep(h1),
.learner-markdown :deep(h2),
.learner-markdown :deep(h3),
.learner-markdown :deep(h4),
.learner-markdown :deep(h5),
.learner-markdown :deep(h6) {
  font-weight: 700;
  line-height: 1.4;
  margin-top: 0.9rem;
  margin-bottom: 0.35rem;
}

.learner-markdown :deep(h1) {
  font-size: 1.25em;
}

.learner-markdown :deep(h2) {
  font-size: 1.125em;
}

.learner-markdown :deep(h3) {
  font-size: 1.05em;
}

.learner-markdown :deep(h4),
.learner-markdown :deep(h5),
.learner-markdown :deep(h6) {
  font-size: 1em;
}

.learner-markdown :deep(> :first-child) {
  margin-top: 0;
}

.learner-markdown :deep(> :last-child) {
  margin-bottom: 0;
}

.learner-markdown :deep(ul),
.learner-markdown :deep(ol) {
  padding-left: 1.4em;
}

.learner-markdown :deep(ul) {
  list-style: disc;
}

.learner-markdown :deep(ol) {
  list-style: decimal;
}

.learner-markdown :deep(li + li) {
  margin-top: 0.25rem;
}

.learner-markdown :deep(strong) {
  font-weight: 700;
}

.learner-markdown :deep(em) {
  font-style: italic;
}

.learner-markdown :deep(s),
.learner-markdown :deep(del) {
  text-decoration: line-through;
}

.learner-markdown :deep(a) {
  color: inherit;
  text-decoration: underline;
  text-underline-offset: 2px;
}

.learner-markdown :deep(blockquote) {
  padding-left: 0.75rem;
  border-left: 3px solid #cbd5e1;
}

.learner-markdown :deep(hr) {
  border: 0;
  border-top: 1px solid #e2e8f0;
  margin: 0.75rem 0;
}

.learner-markdown :deep(code) {
  font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace;
  font-size: 0.92em;
  background: #fff;
  color: #0f172a;
  border: 1px solid #e2e8f0;
  border-radius: 0.375rem;
  padding: 0.05em 0.35em;
  white-space: pre-wrap;
}

.learner-markdown :deep(.lm-code) {
  background: #fff;
  color: #0f172a;
  border: 1px solid #e2e8f0;
  border-radius: 0.75rem;
  padding: 0.4rem 0 0.7rem;
  max-width: 100%;
}

.learner-markdown :deep(.lm-code-bar) {
  display: flex;
  align-items: center;
  gap: 0.5rem;
  min-width: 0;
  min-height: 1.75rem;
  padding: 0.05rem 0.4rem 0.4rem 0.85rem;
}

.learner-markdown :deep(.lm-code-bar .lm-code-lang) {
  flex: 1 1 auto;
  min-width: 0;
  padding: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.learner-markdown :deep(.lm-code-actions) {
  display: flex;
  align-items: center;
  gap: 0.125rem;
  margin-left: auto;
  flex: 0 0 auto;
}

.learner-markdown :deep(.lm-code-btn) {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 1.75rem;
  height: 1.75rem;
  margin: 0;
  padding: 0;
  border: 0;
  border-radius: 0.375rem;
  background: transparent;
  color: #475569;
  cursor: pointer;
  flex: 0 0 auto;
}

.learner-markdown :deep(.lm-code-btn svg) {
  display: block;
}

.learner-markdown :deep(.lm-code-btn:hover),
.learner-markdown :deep(.lm-code-btn[aria-pressed='true']) {
  background: #e2e8f0;
  color: #0f172a;
}

.learner-markdown :deep(.lm-code-btn:focus-visible) {
  outline: 2px solid #94a3b8;
  outline-offset: 1px;
}

.learner-markdown :deep(.lm-code-feedback) {
  display: none;
  margin-left: 0.15rem;
  font-size: 0.75rem;
  line-height: 1.2;
  white-space: nowrap;
}

.learner-markdown :deep(.lm-code-feedback.is-visible) {
  display: inline;
}

.learner-markdown :deep(.lm-code-feedback[data-kind='ok']) {
  color: #047857;
}

.learner-markdown :deep(.lm-code-feedback[data-kind='err']) {
  color: #b91c1c;
}

.learner-markdown :deep(.lm-code--wrap .lm-pre),
.learner-markdown :deep(.lm-code--wrap pre code) {
  width: 100%;
  min-width: 0;
  white-space: pre-wrap;
  overflow-wrap: anywhere;
}

.learner-markdown :deep(.lm-code--wrap .lm-line) {
  width: 100%;
  min-width: 0;
  max-width: 100%;
}

.learner-markdown :deep(.lm-code--wrap .lm-src) {
  flex: 1 1 auto;
  min-width: 0;
  white-space: pre-wrap;
  overflow-wrap: anywhere;
}

.learner-markdown :deep(.lm-code-lang) {
  padding: 0 0.85rem 0.35rem;
  color: #64748b;
  font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace;
  font-size: 0.75rem;
  line-height: 1.2;
}

.learner-markdown :deep(.lm-code-scroll),
.learner-markdown :deep(.lm-table-scroll) {
  overflow-x: auto;
  max-width: 100%;
  overscroll-behavior-x: contain;
}

.learner-markdown :deep(.lm-code-scroll) {
  padding: 0 0.85rem;
}

.learner-markdown :deep(.lm-pre) {
  width: max-content;
  min-width: 100%;
  margin: 0;
  white-space: pre;
  font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace;
  font-size: 0.85em;
  line-height: 1.6;
}

.learner-markdown :deep(pre code) {
  background: transparent;
  color: inherit;
  border: 0;
  border-radius: 0;
  padding: 0;
  font-size: inherit;
  white-space: pre;
}

.learner-markdown :deep(.lm-line) {
  display: flex;
  align-items: baseline;
  width: max-content;
  min-width: 100%;
}

.learner-markdown :deep(.lm-ln) {
  flex: 0 0 auto;
  width: 2.25rem;
  margin-right: 0.75rem;
  text-align: right;
  color: #94a3b8;
  user-select: none;
}

.learner-markdown :deep(.lm-src) {
  white-space: pre;
}

.learner-markdown :deep(table) {
  width: max-content;
  min-width: 100%;
  border-collapse: collapse;
  font-size: 0.92em;
}

.learner-markdown :deep(th),
.learner-markdown :deep(td) {
  border: 1px solid #e2e8f0;
  padding: 0.35rem 0.65rem;
  text-align: left;
  vertical-align: top;
}

.learner-markdown :deep(th) {
  font-weight: 600;
}

.learner-markdown--inverse :deep(code) {
  background: #f8fafc;
  color: #0f172a;
  border-color: #e2e8f0;
}

.learner-markdown--inverse :deep(.lm-code) {
  background: #f8fafc;
  color: #0f172a;
  border-color: #e2e8f0;
}

.learner-markdown--inverse :deep(.lm-code-lang),
.learner-markdown--inverse :deep(.lm-ln) {
  color: #475569;
}

.learner-markdown--inverse :deep(pre code) {
  background: transparent;
  color: inherit;
  border: 0;
}
</style>
