<script setup lang="ts">
import { computed, onBeforeUnmount, ref, watch } from 'vue'

const props = withDefaults(
  defineProps<{
    code?: string | null
    title?: string
  }>(),
  {
    code: '',
    title: '关键图'
  }
)

const viewMode = ref<'rendered' | 'source'>('rendered')
const renderedSvg = ref('')
const renderFailed = ref(false)
const rendering = ref(false)

const trimmedCode = computed(() => (props.code ?? '').trim())
const hasCode = computed(() => trimmedCode.value.length > 0)

let mermaidModule: typeof import('mermaid') | null = null
let renderVersion = 0
const instanceId = Math.random().toString(36).slice(2, 10)

async function loadMermaid() {
  if (!mermaidModule) {
    const loaded = await import('mermaid')
    loaded.default.initialize({
      startOnLoad: false,
      securityLevel: 'strict',
      theme: 'neutral'
    })
    mermaidModule = loaded
  }
  return mermaidModule.default
}

async function renderDiagram() {
  const version = ++renderVersion
  const code = trimmedCode.value
  renderedSvg.value = ''
  renderFailed.value = false
  if (!code) {
    rendering.value = false
    return
  }

  rendering.value = true
  const renderId = `mermaid-${instanceId}-${version}`
  try {
    const mermaid = await loadMermaid()
    if (version !== renderVersion) return
    await mermaid.parse(code)
    if (version !== renderVersion) return
    const result = await mermaid.render(renderId, code)
    if (version !== renderVersion) return
    renderedSvg.value = result.svg
    renderFailed.value = false
  } catch {
    if (version !== renderVersion) return
    renderedSvg.value = ''
    renderFailed.value = true
  } finally {
    if (version === renderVersion) {
      rendering.value = false
    }
    document.getElementById(`d${renderId}`)?.remove()
  }
}

watch(
  () => props.code,
  () => {
    void renderDiagram()
  },
  { immediate: true }
)

onBeforeUnmount(() => {
  renderVersion += 1
})
</script>

<template>
  <div class="rounded-xl border border-slate-200 bg-white overflow-hidden" data-testid="mermaid-diagram">
    <div class="flex flex-wrap items-center justify-between gap-2 px-3 py-2 border-b border-slate-100 bg-slate-50/80">
      <div class="flex items-center gap-2">
        <span class="text-xs font-semibold text-slate-600">{{ title }}</span>
        <span
          v-if="hasCode && renderFailed"
          class="text-[11px] text-amber-700"
          data-testid="mermaid-fallback-hint"
        >
          已按纯文本展示示意图
        </span>
      </div>
      <el-radio-group v-if="hasCode" v-model="viewMode" size="small" data-testid="mermaid-view-toggle">
        <el-radio-button value="rendered">渲染图</el-radio-button>
        <el-radio-button value="source">源码</el-radio-button>
      </el-radio-group>
    </div>

    <div class="p-3 overflow-x-auto">
      <div v-if="!hasCode" class="text-xs text-slate-400 py-2" data-testid="mermaid-empty">
        暂无关键图内容
      </div>

      <template v-else>
        <div v-if="viewMode === 'source'" data-testid="mermaid-source">
          <pre class="mermaid-code">{{ code }}</pre>
        </div>

        <div v-else-if="rendering" class="text-xs text-slate-400 py-2" data-testid="mermaid-loading">
          正在渲染示意图…
        </div>

        <div v-else-if="renderFailed" class="space-y-2" data-testid="mermaid-plain-fallback">
          <p class="text-xs leading-relaxed text-amber-700">
            这张图暂时无法按 Mermaid 渲染，已用等宽纯文本保留原内容，不影响继续编辑、保存或阅读。
          </p>
          <pre class="mermaid-code">{{ code }}</pre>
        </div>

        <div
          v-else
          class="mermaid-output min-h-[80px] flex items-center justify-center"
          data-testid="mermaid-rendered"
          v-html="renderedSvg"
        />
      </template>
    </div>
  </div>
</template>

<style scoped>
.mermaid-code {
  margin: 0;
  padding: 0.75rem;
  border-radius: 0.5rem;
  background: #f8fafc;
  color: #334155;
  font-family: ui-monospace, SFMono-Regular, Menlo, Monaco, Consolas, 'Liberation Mono', monospace;
  font-size: 0.75rem;
  line-height: 1.65;
  white-space: pre-wrap;
  word-break: break-word;
}

.mermaid-output :deep(svg) {
  max-width: 100%;
  height: auto;
}
</style>
