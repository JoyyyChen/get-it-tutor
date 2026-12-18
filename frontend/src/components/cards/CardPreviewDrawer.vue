<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { ArrowLeft, Delete } from '@element-plus/icons-vue'
import { confirmCardsApi, previewCardsApi } from '@/api/card'
import MermaidDiagram from '@/components/cards/MermaidDiagram.vue'
import LearnerMarkdown from '@/components/markdown/LearnerMarkdown.vue'
import type {
  CardCandidate,
  CardPreview,
  CardRelatedPoint,
  ConfirmCardPayload,
  KnowledgeCard
} from '@/types/card'
import type { PointStatus } from '@/types/session'

interface EditableCardBack {
  standard: string
  causalChainText: string
  diagram: string
  misconception: string
  reality: string
  signalsText: string
  userWords: string
  aiNote: string
}

interface EditableCard {
  primaryPointId: number
  primaryPointName: string
  primaryPointStatus: PointStatus
  domains: string[]
  relatedPointIds: number[]
  relatedPoints: CardRelatedPoint[]
  action: 'create' | 'update'
  existingCardId: number | null
  slug: string
  title: string
  front: string
  back: EditableCardBack
}

type TagType = 'success' | 'warning' | 'danger' | 'info' | 'primary'

const props = withDefaults(
  defineProps<{
    modelValue: boolean
    candidates: CardCandidate[]
    initialPointIds?: number[]
    sessionId?: number | null
  }>(),
  {
    initialPointIds: () => [],
    sessionId: null
  }
)

const emit = defineEmits<{
  (e: 'update:modelValue', value: boolean): void
  (e: 'saved', cards: KnowledgeCard[]): void
}>()

const DOMAIN_LABELS: Record<string, string> = {
  code: '编程与代码',
  dsa: '数据结构与算法',
  systems: '操作系统与底层',
  network: '计算机网络',
  database: '数据库与存储',
  tooling: '工程工具与部署'
}

const STATUS_LABELS: Record<string, string> = {
  unknown: '未知',
  in_progress: '学习中',
  learned: '新学会',
  mastered: '已掌握',
  parked: '已搁置',
  blocked: '前置卡住'
}

const visible = computed({
  get: () => props.modelValue,
  set: (value: boolean) => emit('update:modelValue', value)
})

const step = ref<'select' | 'edit'>('select')
const selectedPointIds = ref<number[]>([])
const previewCards = ref<EditableCard[]>([])
const activeIndex = ref(0)
const generating = ref(false)
const saving = ref(false)

const selectedCount = computed(() => selectedPointIds.value.length)
const canPreview = computed(() => selectedCount.value > 0 && !generating.value)
const canSave = computed(() => previewCards.value.length > 0 && !saving.value)
const activeCard = computed<EditableCard | null>(() => previewCards.value[activeIndex.value] ?? null)

watch(
  () => props.modelValue,
  (open) => {
    if (open) {
      resetDrawer()
    }
  }
)

function resetDrawer() {
  step.value = 'select'
  previewCards.value = []
  activeIndex.value = 0
  generating.value = false
  saving.value = false
  const eligibleIds = new Set(props.candidates.filter((item) => item.eligible).map((item) => item.id))
  selectedPointIds.value = Array.from(new Set(props.initialPointIds))
    .filter((id) => eligibleIds.has(id))
    .slice(0, 5)
}

function statusLabel(status: string): string {
  return STATUS_LABELS[status] || status
}

function statusTagType(status: PointStatus | string): TagType {
  if (status === 'mastered') return 'success'
  if (status === 'learned' || status === 'in_progress') return 'primary'
  if (status === 'parked') return 'warning'
  if (status === 'blocked') return 'danger'
  return 'info'
}

function domainLabel(domain: string): string {
  return DOMAIN_LABELS[domain] || domain
}

function isSelected(pointId: number): boolean {
  return selectedPointIds.value.includes(pointId)
}

function isCandidateDisabled(candidate: CardCandidate): boolean {
  return !candidate.eligible || (selectedCount.value >= 5 && !isSelected(candidate.id))
}

function toggleCandidate(candidate: CardCandidate) {
  if (!candidate.eligible) return
  const index = selectedPointIds.value.indexOf(candidate.id)
  if (index >= 0) {
    selectedPointIds.value.splice(index, 1)
    return
  }
  if (selectedPointIds.value.length >= 5) {
    ElMessage.warning('一次最多选择 5 个知识点')
    return
  }
  selectedPointIds.value.push(candidate.id)
}

function toEditableCard(preview: CardPreview): EditableCard {
  return {
    primaryPointId: preview.primaryPointId,
    primaryPointName: preview.primaryPointName,
    primaryPointStatus: preview.primaryPointStatus,
    domains: [...preview.domains],
    relatedPointIds: [...preview.relatedPointIds],
    relatedPoints: preview.relatedPoints.map((point) => ({ ...point, domains: [...point.domains] })),
    action: preview.action,
    existingCardId: preview.existingCardId,
    slug: preview.slug,
    title: preview.title,
    front: preview.front,
    back: {
      standard: preview.back.standard,
      causalChainText: preview.back.causalChain.join('\n'),
      diagram: preview.back.diagram,
      misconception: preview.back.misconception,
      reality: preview.back.reality,
      signalsText: preview.back.signals.join('\n'),
      userWords: preview.back.userWords || '',
      aiNote: preview.back.aiNote || ''
    }
  }
}

function splitLines(value: string): string[] {
  return value
    .split(/\r?\n/)
    .map((line) => line.trim())
    .filter((line) => line.length > 0)
}

async function generatePreview() {
  if (selectedPointIds.value.length < 1) {
    ElMessage.warning('请至少选择 1 个已学会的知识点')
    return
  }
  if (selectedPointIds.value.length > 5) {
    ElMessage.warning('一次最多选择 5 个知识点')
    return
  }
  generating.value = true
  try {
    const response = await previewCardsApi({
      pointIds: [...selectedPointIds.value],
      sessionId: props.sessionId ?? undefined
    })
    previewCards.value = response.cards.map(toEditableCard)
    activeIndex.value = 0
    if (previewCards.value.length === 0) {
      ElMessage.warning('没有生成可用的卡片草稿，请重试')
      return
    }
    step.value = 'edit'
  } catch (err: unknown) {
    ElMessage.error(extractError(err, '生成知识卡片预览失败，请重试'))
  } finally {
    generating.value = false
  }
}

function backToSelection() {
  step.value = 'select'
  previewCards.value = []
  activeIndex.value = 0
}

function removePreview(index: number) {
  previewCards.value.splice(index, 1)
  activeIndex.value = Math.min(activeIndex.value, Math.max(0, previewCards.value.length - 1))
  if (previewCards.value.length === 0) {
    activeIndex.value = 0
  }
}

function validateBeforeSave(): string | null {
  for (const [index, card] of previewCards.value.entries()) {
    const prefix = `第 ${index + 1} 张卡片`
    if (!card.title.trim()) {
      activeIndex.value = index
      return `${prefix}的标题不能为空`
    }
    if (!card.front.trim()) {
      activeIndex.value = index
      return `${prefix}的正面场景题不能为空`
    }
    if (!card.back.standard.trim()) {
      activeIndex.value = index
      return `${prefix}的标准说法不能为空`
    }
    if (splitLines(card.back.causalChainText).length === 0) {
      activeIndex.value = index
      return `${prefix}的因果链至少需要 1 条有效步骤`
    }
  }
  return null
}

async function saveCards() {
  if (previewCards.value.length === 0) {
    ElMessage.warning('请至少保留 1 张知识卡片')
    return
  }
  const validationMessage = validateBeforeSave()
  if (validationMessage) {
    ElMessage.warning(validationMessage)
    return
  }

  const cards: ConfirmCardPayload[] = previewCards.value.map((card) => ({
    primaryPointId: card.primaryPointId,
    relatedPointIds: [...card.relatedPointIds],
    slug: card.slug,
    title: card.title.trim(),
    front: card.front.trim(),
    back: {
      standard: card.back.standard.trim(),
      causalChain: splitLines(card.back.causalChainText),
      diagram: card.back.diagram.trim(),
      misconception: card.back.misconception.trim(),
      reality: card.back.reality.trim(),
      signals: splitLines(card.back.signalsText)
    }
  }))

  saving.value = true
  try {
    const response = await confirmCardsApi({ cards })
    ElMessage.success(`已确认保存 ${response.cards.length} 张知识卡片`)
    emit('saved', response.cards)
    visible.value = false
  } catch (err: unknown) {
    ElMessage.error(extractError(err, '确认保存知识卡片失败，请重试'))
  } finally {
    saving.value = false
  }
}

function extractError(err: unknown, fallback: string): string {
  if (typeof err === 'object' && err !== null) {
    const maybe = err as { response?: { data?: { message?: string } }; message?: string }
    if (maybe.response?.data?.message) return maybe.response.data.message
    if (maybe.message) return maybe.message
  }
  return fallback
}
</script>

<template>
  <el-drawer
    v-model="visible"
    size="min(1180px, 96vw)"
    :close-on-click-modal="!saving && !generating"
    destroy-on-close
  >
    <template #header>
      <div class="pr-8">
        <div class="flex flex-wrap items-center gap-2">
          <h2 class="text-base font-semibold text-slate-900">生成 / 更新知识卡片</h2>
          <el-tag
            v-if="sessionId"
            size="small"
            type="info"
            effect="plain"
          >
            已关联来源会话上下文
          </el-tag>
        </div>
        <div class="mt-2 flex flex-wrap items-center gap-2 text-xs text-slate-400">
          <span :class="step === 'select' ? 'font-semibold text-blue-700' : ''">1. 选择知识点</span>
          <span>→</span>
          <span :class="step === 'edit' ? 'font-semibold text-blue-700' : ''">2. 预览与编辑</span>
          <span>→</span>
          <span>3. 确认保存</span>
        </div>
      </div>
    </template>

    <div v-if="step === 'select'" class="space-y-4" data-testid="card-preview-select-step">
      <div class="rounded-xl border border-blue-100 bg-blue-50/60 px-4 py-3 text-xs leading-relaxed text-blue-900">
        选择 1~5 个状态为「新学会」或「已掌握」的知识点。多选会按「一个知识点一张卡」拆分成多张独立预览，并自动互相关联。
        未学会的知识点会灰显且不可选择。
      </div>

      <div class="flex flex-wrap items-center justify-between gap-2">
        <div class="text-sm font-semibold text-slate-800">选择知识点</div>
        <el-tag :type="selectedCount >= 5 ? 'warning' : 'info'" effect="plain">
          已选 {{ selectedCount }} / 5
        </el-tag>
      </div>

      <div v-if="candidates.length === 0" class="rounded-xl border border-dashed border-slate-200 py-10 text-center text-sm text-slate-400">
        暂无知识点，请先完成小测验学会一个知识点后再回来制卡。
      </div>

      <div v-else class="grid gap-3 md:grid-cols-2">
        <div
          v-for="candidate in candidates"
          :key="candidate.id"
          class="rounded-xl border p-3.5 transition-colors"
          :class="
            candidate.eligible
              ? isSelected(candidate.id)
                ? 'border-blue-300 bg-blue-50/40'
                : 'border-slate-200 bg-white'
              : 'border-slate-100 bg-slate-50 text-slate-400'
          "
          :data-testid="`card-candidate-${candidate.id}`"
        >
          <div class="flex items-start gap-3">
            <el-checkbox
              class="mt-0.5 shrink-0"
              :model-value="isSelected(candidate.id)"
              :disabled="isCandidateDisabled(candidate)"
              :aria-label="`选择知识点：${candidate.name}`"
              @change="toggleCandidate(candidate)"
            />
            <div class="min-w-0 flex-1">
              <div class="flex flex-wrap items-center gap-2">
                <span
                  class="text-sm font-semibold"
                  :class="candidate.eligible ? 'text-slate-800' : 'text-slate-500'"
                >
                  {{ candidate.name }}
                </span>
                <el-tag size="small" :type="statusTagType(candidate.status)" effect="plain">
                  {{ statusLabel(candidate.status) }}
                </el-tag>
              </div>
              <div class="mt-1.5 flex flex-wrap gap-1">
                <span
                  v-for="domain in candidate.domains"
                  :key="domain"
                  class="rounded bg-slate-100 px-1.5 py-0.5 text-[11px] text-slate-500"
                >
                  {{ domainLabel(domain) }}
                </span>
              </div>
              <p v-if="candidate.stickingPoint" class="mt-1.5 text-xs text-slate-400 line-clamp-2">
                卡点：{{ candidate.stickingPoint }}
              </p>

              <p
                v-if="!candidate.eligible"
                class="mt-2 rounded-lg border border-amber-200 bg-amber-50 px-2.5 py-2 text-xs leading-relaxed text-amber-800"
                :data-testid="`card-candidate-reason-${candidate.id}`"
              >
                {{ candidate.ineligibleReason || '该知识点尚未学会，请先完成小测验或等学会后再制作知识卡片' }}
              </p>
              <p
                v-else
                class="mt-2 text-xs"
                :class="candidate.hasCard ? 'text-amber-700' : 'text-emerald-700'"
              >
                {{ candidate.hasCard ? '已有卡片：确认后将更新原卡，不新增第二张' : '尚无卡片：确认后将新建一张' }}
              </p>
            </div>
          </div>
        </div>
      </div>
    </div>

    <div v-else class="space-y-4" data-testid="card-preview-edit-step">
      <div v-if="previewCards.length === 0" class="rounded-xl border border-dashed border-slate-200 py-14 text-center">
        <p class="text-sm text-slate-500">已移除全部草稿卡片。</p>
        <el-button class="mt-3" @click="backToSelection">返回重选知识点</el-button>
      </div>

      <template v-else>
        <div class="flex flex-wrap items-start justify-between gap-3">
          <p class="text-sm leading-relaxed text-slate-600">
            已生成 {{ previewCards.length }} 张独立卡片草稿。可逐张预览并编辑正反面字段，也可移除不需要的草稿；确认后才会写入数据库。
          </p>
          <el-button size="small" @click="backToSelection">返回重选知识点</el-button>
        </div>

        <div class="grid gap-4 lg:grid-cols-[230px_minmax(0,1fr)]">
          <aside class="space-y-2">
            <div class="px-1 text-xs font-semibold text-slate-500">
              草稿卡片（{{ previewCards.length }}）
            </div>
            <div
              v-for="(card, index) in previewCards"
              :key="card.primaryPointId"
              class="flex items-center gap-1 rounded-xl border p-2 transition-colors"
              :class="
                index === activeIndex
                  ? 'border-blue-300 bg-blue-50/60'
                  : 'border-slate-100 bg-white hover:border-slate-200'
              "
            >
              <button
                type="button"
                class="min-w-0 flex-1 rounded-lg px-1.5 py-1 text-left"
                @click="activeIndex = index"
              >
                <div class="text-xs font-semibold leading-snug text-slate-800 line-clamp-2">
                  {{ index + 1 }}. {{ card.primaryPointName }}
                </div>
                <div class="mt-1 flex flex-wrap items-center gap-1">
                  <el-tag
                    size="small"
                    :type="card.action === 'update' ? 'warning' : 'success'"
                    effect="plain"
                  >
                    {{ card.action === 'update' ? '更新原卡' : '新建卡片' }}
                  </el-tag>
                </div>
                <div class="mt-1 text-[11px] text-slate-400 line-clamp-1">
                  <LearnerMarkdown v-if="card.title" inline :source="card.title" />
                  <template v-else>（标题待填写）</template>
                </div>
              </button>
              <el-button
                :icon="Delete"
                circle
                plain
                size="small"
                aria-label="移除草稿卡片"
                data-testid="remove-preview-card-btn"
                @click.stop="removePreview(index)"
              />
            </div>
          </aside>

          <section
            v-if="activeCard"
            class="min-w-0 space-y-4 rounded-2xl border border-slate-200 bg-white p-4"
            data-testid="card-preview-editor"
          >
            <div class="flex flex-wrap items-start justify-between gap-2 border-b border-slate-100 pb-3">
              <div class="min-w-0">
                <div class="text-xs font-semibold text-slate-500">主知识点</div>
                <div class="mt-1 flex flex-wrap items-center gap-2">
                  <span class="text-base font-semibold text-slate-900">{{ activeCard.primaryPointName }}</span>
                  <el-tag
                    size="small"
                    :type="activeCard.action === 'update' ? 'warning' : 'success'"
                    effect="plain"
                  >
                    {{ activeCard.action === 'update' ? '确认后更新原有卡片' : '确认后新建卡片' }}
                  </el-tag>
                </div>
                <div v-if="activeCard.relatedPoints.length > 0" class="mt-2 flex flex-wrap items-center gap-1.5">
                  <span class="text-[11px] text-slate-400">将关联：</span>
                  <el-tag
                    v-for="point in activeCard.relatedPoints"
                    :key="point.id"
                    size="small"
                    type="info"
                    effect="plain"
                  >
                    {{ point.name }}
                  </el-tag>
                </div>
              </div>
            </div>

            <div class="space-y-3 rounded-xl border border-blue-100 bg-blue-50/30 p-4">
              <div class="text-xs font-semibold text-blue-700">正面 · 场景题</div>
              <div>
                <div class="mb-1 text-xs text-slate-500">卡片标题</div>
                <el-input
                  v-model="activeCard.title"
                  maxlength="255"
                  show-word-limit
                  placeholder="给这张知识卡片一个有辨识度的标题"
                  data-testid="preview-title-input"
                />
              </div>
              <div>
                <div class="mb-1 text-xs text-slate-500">正面场景题</div>
                <el-input
                  v-model="activeCard.front"
                  type="textarea"
                  :autosize="{ minRows: 3, maxRows: 8 }"
                  placeholder="描述一个需要迁移应用该知识点的具体场景"
                  data-testid="preview-front-input"
                />
                <div
                  v-if="activeCard.front.trim()"
                  class="mt-2 text-sm leading-relaxed text-slate-800"
                  data-testid="preview-front-render"
                >
                  <LearnerMarkdown :source="activeCard.front" />
                </div>
              </div>
            </div>

            <div class="space-y-4 rounded-xl border border-emerald-100 bg-emerald-50/30 p-4">
              <div class="text-xs font-semibold text-emerald-700">背面 · 结构化解析</div>
              <div>
                <div class="mb-1 text-xs text-slate-500">标准说法</div>
                <el-input
                  v-model="activeCard.back.standard"
                  type="textarea"
                  :autosize="{ minRows: 2, maxRows: 6 }"
                  placeholder="用精炼准确的话概括原理"
                  data-testid="preview-standard-input"
                />
                <div
                  v-if="activeCard.back.standard.trim()"
                  class="mt-2 text-sm leading-relaxed text-slate-800"
                  data-testid="preview-standard-render"
                >
                  <LearnerMarkdown :source="activeCard.back.standard" />
                </div>
              </div>
              <div>
                <div class="mb-1 text-xs text-slate-500">因果链（每行一条，至少 1 条）</div>
                <el-input
                  v-model="activeCard.back.causalChainText"
                  type="textarea"
                  :autosize="{ minRows: 3, maxRows: 10 }"
                  placeholder="按因果顺序逐行填写步骤"
                  data-testid="preview-causal-chain-input"
                />
                <div
                  v-if="splitLines(activeCard.back.causalChainText).length"
                  class="mt-2 space-y-2"
                  data-testid="preview-causal-render"
                >
                  <div
                    v-for="(step, index) in splitLines(activeCard.back.causalChainText)"
                    :key="`${index}-${step}`"
                    class="flex items-start gap-2.5 text-sm leading-relaxed text-slate-800"
                  >
                    <span class="mt-0.5 flex h-5 w-5 shrink-0 items-center justify-center rounded-full bg-blue-100 text-[11px] font-semibold text-blue-700">
                      {{ index + 1 }}
                    </span>
                    <LearnerMarkdown class="min-w-0 flex-1" :source="step" />
                  </div>
                </div>
              </div>
              <div class="space-y-2">
                <div class="mb-1 text-xs text-slate-500">关键图（优先 Mermaid；也可保留纯文本示意）</div>
                <el-input
                  v-model="activeCard.back.diagram"
                  type="textarea"
                  :autosize="{ minRows: 4, maxRows: 10 }"
                  placeholder="例如：flowchart LR&#10;  A[触发条件] --> B[关键机制]"
                  data-testid="preview-diagram-input"
                />
                <MermaidDiagram :code="activeCard.back.diagram" title="关键图实时预览" />
              </div>
              <div class="grid gap-3 md:grid-cols-2">
                <div>
                  <div class="mb-1 text-xs text-slate-500">常见误区</div>
                  <el-input
                    v-model="activeCard.back.misconception"
                    type="textarea"
                    :autosize="{ minRows: 2, maxRows: 5 }"
                    placeholder="容易混淆的点（可为空）"
                    data-testid="preview-misconception-input"
                  />
                  <div
                    v-if="activeCard.back.misconception.trim()"
                    class="mt-2 text-sm leading-relaxed text-slate-800"
                    data-testid="preview-misconception-render"
                  >
                    <LearnerMarkdown :source="activeCard.back.misconception" />
                  </div>
                </div>
                <div>
                  <div class="mb-1 text-xs text-slate-500">实际情况</div>
                  <el-input
                    v-model="activeCard.back.reality"
                    type="textarea"
                    :autosize="{ minRows: 2, maxRows: 5 }"
                    placeholder="对应的真相（可为空）"
                    data-testid="preview-reality-input"
                  />
                  <div
                    v-if="activeCard.back.reality.trim()"
                    class="mt-2 text-sm leading-relaxed text-slate-800"
                    data-testid="preview-reality-render"
                  >
                    <LearnerMarkdown :source="activeCard.back.reality" />
                  </div>
                </div>
              </div>
              <div>
                <div class="mb-1 text-xs text-slate-500">同类题识别信号（每行一条）</div>
                <el-input
                  v-model="activeCard.back.signalsText"
                  type="textarea"
                  :autosize="{ minRows: 2, maxRows: 6 }"
                  placeholder="例如：报 Cannot assign requested address"
                  data-testid="preview-signals-input"
                />
                <div
                  v-if="splitLines(activeCard.back.signalsText).length"
                  class="mt-2 flex flex-wrap gap-2"
                  data-testid="preview-signals-render"
                >
                  <div
                    v-for="(signal, index) in splitLines(activeCard.back.signalsText)"
                    :key="`${index}-${signal}`"
                    class="w-fit max-w-full min-w-0 rounded-lg border border-amber-200 bg-amber-50 px-2.5 py-1.5 text-xs leading-relaxed text-amber-900"
                  >
                    <LearnerMarkdown :source="signal" />
                  </div>
                </div>
              </div>
            </div>

            <div class="rounded-xl border border-slate-200 bg-slate-50/70 p-4">
              <div class="text-xs font-semibold text-slate-600">实时来自主知识点（只读）</div>
              <p class="mt-1 text-[11px] leading-relaxed text-slate-400">
                用户原话与 AI 纠正始终实时读取知识点记录，不在卡片背面另存副本，此处的文本也不会随确认保存写入 back_json。
              </p>
              <div class="mt-3 grid gap-3 md:grid-cols-2">
                <div class="rounded-lg border border-blue-100 bg-white p-3">
                  <div class="text-[11px] font-semibold text-blue-700">用户原话</div>
                  <div class="mt-1 text-xs leading-relaxed text-slate-700">
                    <LearnerMarkdown v-if="activeCard.back.userWords" :source="activeCard.back.userWords" />
                    <template v-else>暂无原话</template>
                  </div>
                </div>
                <div class="rounded-lg border border-emerald-100 bg-white p-3">
                  <div class="text-[11px] font-semibold text-emerald-700">AI 纠正</div>
                  <div class="mt-1 text-xs leading-relaxed text-slate-700">
                    <LearnerMarkdown v-if="activeCard.back.aiNote" :source="activeCard.back.aiNote" />
                    <template v-else>暂无 AI 纠正</template>
                  </div>
                </div>
              </div>
            </div>
          </section>
        </div>
      </template>
    </div>

    <template #footer>
      <div class="flex flex-wrap items-center justify-between gap-3">
        <span class="text-xs text-slate-400">
          {{ step === 'select' ? '预览不会写入数据库；确认前请先选择 1~5 个已学会知识点。' : '保存前仍可逐张修改；确认后会按主知识点新建或更新原卡。' }}
        </span>
        <div class="flex items-center gap-2">
          <template v-if="step === 'select'">
            <el-button :disabled="generating" @click="visible = false">取消</el-button>
            <el-button
              type="primary"
              :loading="generating"
              :disabled="!canPreview"
              data-testid="generate-preview-btn"
              @click="generatePreview"
            >
              生成预览
            </el-button>
          </template>
          <template v-else>
            <el-button :icon="ArrowLeft" :disabled="saving" @click="backToSelection">
              返回重选
            </el-button>
            <el-button
              type="primary"
              :loading="saving"
              :disabled="!canSave"
              data-testid="confirm-save-cards-btn"
              @click="saveCards"
            >
              确认保存（{{ previewCards.length }}）
            </el-button>
          </template>
        </div>
      </div>
    </template>
  </el-drawer>
</template>
