<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { Collection, Plus, Refresh, Search } from '@element-plus/icons-vue'
import { getCardDetailApi, listCardCandidatesApi, listCardsApi } from '@/api/card'
import CardPreviewDrawer from '@/components/cards/CardPreviewDrawer.vue'
import MermaidDiagram from '@/components/cards/MermaidDiagram.vue'
import LearnerMarkdown from '@/components/markdown/LearnerMarkdown.vue'
import type { CardCandidate, CardRelatedPoint, KnowledgeCard } from '@/types/card'
import type { PointStatus } from '@/types/session'

type TagType = 'success' | 'warning' | 'danger' | 'info' | 'primary'

const route = useRoute()
const router = useRouter()

const DOMAIN_LABELS: Record<string, string> = {
  code: '编程与代码',
  dsa: '数据结构与算法',
  systems: '操作系统与底层',
  network: '计算机网络',
  database: '数据库与存储',
  tooling: '工程工具与部署'
}

const domainOptions = [
  { value: 'all', label: '全部领域' },
  ...Object.entries(DOMAIN_LABELS).map(([value, label]) => ({ value, label }))
]

const STATUS_LABELS: Record<string, string> = {
  unknown: '未知',
  in_progress: '学习中',
  learned: '新学会',
  mastered: '已掌握',
  parked: '已搁置',
  blocked: '前置卡住'
}

const cards = ref<KnowledgeCard[]>([])
const candidates = ref<CardCandidate[]>([])
const loading = ref(false)
const detailLoading = ref(false)
const keyword = ref('')
const domainFilter = ref('all')
const selectedCardId = ref<number | null>(null)
const selectedCard = ref<KnowledgeCard | null>(null)
const showBack = ref(false)

const drawerVisible = ref(false)
const pendingPointIds = ref<number[]>([])
const pendingSessionId = ref<number | null>(null)

let listRequestSeq = 0
let detailRequestSeq = 0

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

function formatTime(value: string | null | undefined): string {
  if (!value) return '未知'
  const date = new Date(value)
  if (Number.isNaN(date.getTime())) return value
  return date.toLocaleString('zh-CN', {
    hour12: false,
    month: '2-digit',
    day: '2-digit',
    hour: '2-digit',
    minute: '2-digit'
  })
}

function parseQueryId(value: unknown): number | null {
  const raw = Array.isArray(value) ? value[0] : value
  if (typeof raw !== 'string' || raw.trim() === '') return null
  const parsed = Number(raw)
  return Number.isInteger(parsed) && parsed > 0 ? parsed : null
}

function extractError(err: unknown, fallback: string): string {
  if (typeof err === 'object' && err !== null) {
    const maybe = err as { response?: { data?: { message?: string } }; message?: string }
    if (maybe.response?.data?.message) return maybe.response.data.message
    if (maybe.message) return maybe.message
  }
  return fallback
}

async function loadCandidates() {
  try {
    const response = await listCardCandidatesApi()
    candidates.value = response.candidates
  } catch (err: unknown) {
    ElMessage.error(extractError(err, '加载可制卡知识点失败'))
  }
}

async function loadCardDetail(cardId: number, resetFace = true) {
  const requestSeq = ++detailRequestSeq
  detailLoading.value = true
  try {
    const detail = await getCardDetailApi(cardId)
    if (requestSeq !== detailRequestSeq) return
    selectedCardId.value = cardId
    selectedCard.value = detail
    if (resetFace) {
      showBack.value = false
    }
  } catch (err: unknown) {
    if (requestSeq === detailRequestSeq) {
      ElMessage.error(extractError(err, '加载卡片详情失败'))
    }
  } finally {
    if (requestSeq === detailRequestSeq) {
      detailLoading.value = false
    }
  }
}

async function loadCards(preferredCardId: number | null = null) {
  const requestSeq = ++listRequestSeq
  loading.value = true
  try {
    const response = await listCardsApi({
      keyword: keyword.value,
      domain: domainFilter.value === 'all' ? undefined : domainFilter.value
    })
    if (requestSeq !== listRequestSeq) return
    cards.value = response.cards
    if (preferredCardId != null) {
      selectedCardId.value = preferredCardId
      showBack.value = false
    }

    if (selectedCardId.value != null) {
      const selectedSummary = cards.value.find((card) => card.id === selectedCardId.value)
      if (selectedSummary) {
        selectedCard.value = selectedSummary
        await loadCardDetail(selectedSummary.id)
        return
      }
    }

    if (cards.value.length > 0) {
      selectedCardId.value = cards.value[0].id
      selectedCard.value = cards.value[0]
      await loadCardDetail(cards.value[0].id)
    } else {
      selectedCardId.value = null
      selectedCard.value = null
      showBack.value = false
    }
  } catch (err: unknown) {
    if (requestSeq === listRequestSeq) {
      ElMessage.error(extractError(err, '加载知识卡片列表失败'))
    }
  } finally {
    if (requestSeq === listRequestSeq) {
      loading.value = false
    }
  }
}

async function selectCard(cardId: number) {
  const summary = cards.value.find((card) => card.id === cardId)
  if (summary) {
    selectedCardId.value = cardId
    selectedCard.value = summary
    showBack.value = false
  }
  await loadCardDetail(cardId)
}

async function handleRefresh() {
  await Promise.all([loadCards(selectedCardId.value), loadCandidates()])
}

async function clearFilters() {
  keyword.value = ''
  domainFilter.value = 'all'
  await loadCards(selectedCardId.value)
}

async function openPreviewDrawer(pointIds: number[] = [], sessionId: number | null = null) {
  await loadCandidates()
  pendingPointIds.value = [...pointIds]
  pendingSessionId.value = sessionId
  drawerVisible.value = true
}

async function handleSaved(savedCards: KnowledgeCard[]) {
  drawerVisible.value = false
  keyword.value = ''
  domainFilter.value = 'all'
  const preferredCardId = savedCards[0]?.id ?? null
  await Promise.all([loadCards(preferredCardId), loadCandidates()])
}

async function openRelatedPointCard(point: CardRelatedPoint) {
  const targetCardId = point.cardId
  if (!point.hasCard || targetCardId == null) return
  const isVisible = cards.value.some((card) => card.id === targetCardId)
  if (!isVisible && (keyword.value || domainFilter.value !== 'all')) {
    keyword.value = ''
    domainFilter.value = 'all'
    await loadCards(targetCardId)
    return
  }
  if (!isVisible) {
    await loadCards(targetCardId)
    return
  }
  await selectCard(targetCardId)
}

onMounted(async () => {
  const initialPointId = parseQueryId(route.query.pointId)
  const initialSessionId = parseQueryId(route.query.sessionId)

  await Promise.all([loadCards(), loadCandidates()])

  if (initialPointId != null) {
    pendingPointIds.value = [initialPointId]
    pendingSessionId.value = initialSessionId
    drawerVisible.value = true
  }
})
</script>

<template>
  <div class="mx-auto max-w-[1440px] space-y-5">
    <section class="flex flex-wrap items-start justify-between gap-4 rounded-2xl border border-slate-200 bg-white p-5 shadow-sm">
      <div class="min-w-0">
        <div class="inline-flex items-center rounded-full bg-blue-50 px-3 py-1 text-xs font-semibold text-blue-700">
          知识卡片
        </div>
        <h2 class="mt-2 text-xl font-semibold text-slate-900">把学懂的知识点沉淀成可复习的正反面卡片</h2>
        <p class="mt-1.5 max-w-3xl text-sm leading-relaxed text-slate-500">
          只给「新学会」或「已掌握」的知识点制卡，一个知识点一张。先预览、再编辑、最后确认保存；原话与 AI 纠正始终实时来自知识点记录。
        </p>
      </div>
      <div class="flex shrink-0 flex-wrap items-center gap-2">
        <el-button :icon="Refresh" plain :loading="loading" @click="handleRefresh">
          刷新
        </el-button>
        <el-button
          type="primary"
          :icon="Plus"
          data-testid="open-card-drawer-btn"
          @click="openPreviewDrawer()"
        >
          生成 / 更新知识卡片
        </el-button>
      </div>
    </section>

    <div class="grid grid-cols-1 items-start gap-5 xl:grid-cols-[360px_minmax(0,1fr)]">
      <aside
        class="overflow-hidden rounded-2xl border border-slate-200 bg-white shadow-sm xl:sticky xl:top-0"
        v-loading="loading"
      >
        <div class="space-y-3 border-b border-slate-100 p-4">
          <div class="flex flex-wrap gap-2">
            <el-input
              v-model="keyword"
              class="min-w-[190px] flex-1"
              clearable
              placeholder="搜索标题、场景、标准说法..."
              data-testid="card-keyword-input"
              @keyup.enter="loadCards()"
              @clear="loadCards()"
            >
              <template #prefix>
                <el-icon><Search /></el-icon>
              </template>
            </el-input>
            <el-select
              v-model="domainFilter"
              class="w-40"
              data-testid="card-domain-filter"
              @change="loadCards()"
            >
              <el-option
                v-for="item in domainOptions"
                :key="item.value"
                :label="item.label"
                :value="item.value"
              />
            </el-select>
          </div>
          <div class="flex items-center justify-between gap-2 text-xs text-slate-400">
            <span>共 {{ cards.length }} 张卡片</span>
            <button
              v-if="keyword || domainFilter !== 'all'"
              type="button"
              class="text-blue-600 hover:text-blue-700"
              @click="clearFilters()"
            >
              清空筛选
            </button>
          </div>
        </div>

        <div class="max-h-[calc(100vh-23rem)] min-h-[180px] space-y-2 overflow-y-auto p-3">
          <div
            v-if="!loading && cards.length === 0"
            class="rounded-xl border border-dashed border-slate-200 px-4 py-10 text-center text-xs leading-relaxed text-slate-400"
          >
            <template v-if="keyword || domainFilter !== 'all'">
              没有找到符合筛选条件的知识卡片。
            </template>
            <template v-else>
              还没有知识卡片。点击右上角按钮，从已学会的知识点生成第一张卡片吧。
            </template>
          </div>

          <button
            v-for="card in cards"
            :key="card.id"
            type="button"
            :data-testid="`card-list-item-${card.id}`"
            class="w-full rounded-xl border p-3 text-left transition-colors"
            :class="
              selectedCardId === card.id
                ? 'border-blue-300 bg-blue-50/70'
                : 'border-slate-100 hover:border-slate-200 hover:bg-slate-50'
            "
            @click="selectCard(card.id)"
          >
            <div class="flex items-start justify-between gap-2">
              <div class="text-sm font-semibold leading-snug text-slate-800 line-clamp-2">
                <LearnerMarkdown inline :source="card.title" />
              </div>
              <el-tag
                size="small"
                :type="statusTagType(card.primaryPointStatus)"
                effect="plain"
              >
                {{ statusLabel(card.primaryPointStatus) }}
              </el-tag>
            </div>
            <div class="mt-1.5 text-xs text-slate-500 line-clamp-1">
              {{ card.primaryPointName }}
            </div>
            <div class="mt-2 flex flex-wrap gap-1">
              <el-tag
                v-for="domain in card.domains"
                :key="domain"
                size="small"
                type="info"
                effect="plain"
              >
                {{ domainLabel(domain) }}
              </el-tag>
            </div>
            <div class="mt-2 text-[11px] text-slate-400">
              更新于 {{ formatTime(card.updatedAt) }}
            </div>
          </button>
        </div>
      </aside>

      <section
        v-loading="detailLoading"
        class="min-h-[480px] min-w-0 rounded-2xl border border-slate-200 bg-white p-5 shadow-sm"
      >
        <template v-if="selectedCard">
          <div class="flex flex-wrap items-start justify-between gap-3">
            <div class="min-w-0 flex-1">
              <div class="flex flex-wrap items-center gap-2">
                <h3 class="text-lg font-semibold leading-snug text-slate-900">
                  <LearnerMarkdown inline :source="selectedCard.title" />
                </h3>
                <el-tag
                  size="small"
                  :type="statusTagType(selectedCard.primaryPointStatus)"
                  effect="plain"
                >
                  {{ statusLabel(selectedCard.primaryPointStatus) }}
                </el-tag>
              </div>
              <div class="mt-1.5 text-xs text-slate-500">
                主知识点：{{ selectedCard.primaryPointName }}
              </div>
              <div class="mt-2 flex flex-wrap gap-1">
                <el-tag
                  v-for="domain in selectedCard.domains"
                  :key="domain"
                  size="small"
                  type="info"
                  effect="plain"
                >
                  {{ domainLabel(domain) }}
                </el-tag>
              </div>
            </div>
            <div class="flex shrink-0 flex-wrap gap-2">
              <el-button
                size="small"
                type="primary"
                plain
                data-testid="review-this-card-btn"
                :disabled="
                  selectedCard.primaryPointStatus !== 'learned' &&
                  selectedCard.primaryPointStatus !== 'mastered'
                "
                @click="router.push({ path: '/review', query: { cardId: String(selectedCard.id) } })"
              >
                立即复习此卡
              </el-button>
              <el-button
                size="small"
                plain
                data-testid="update-selected-card-btn"
                @click="openPreviewDrawer([selectedCard.primaryPointId])"
              >
                更新这张卡片
              </el-button>
            </div>
          </div>

          <div class="mt-4 flex flex-wrap items-center justify-between gap-3 rounded-xl border border-slate-200 bg-slate-50 p-2.5">
            <el-radio-group v-model="showBack" data-testid="card-face-toggle">
              <el-radio-button :value="false">正面 · 场景题</el-radio-button>
              <el-radio-button :value="true">背面 · 完整解析</el-radio-button>
            </el-radio-group>
            <span class="px-1 text-xs text-slate-400">
              {{ showBack ? '当前正在阅读背面' : '切换到背面查看完整解析' }}
            </span>
          </div>

          <div
            v-if="!showBack"
            class="mt-4 rounded-2xl border border-blue-100 bg-gradient-to-br from-blue-50/80 to-white p-5"
            data-testid="card-front"
          >
            <div class="text-xs font-semibold uppercase tracking-wide text-blue-700">正面 · 场景题</div>
            <div class="mt-3 text-base leading-relaxed text-slate-800">
              <LearnerMarkdown v-if="selectedCard.front" :source="selectedCard.front" />
            </div>
            <div class="mt-5 flex flex-wrap items-center justify-between gap-3 border-t border-blue-100 pt-3">
              <span class="text-xs text-slate-400">更新于 {{ formatTime(selectedCard.updatedAt) }}</span>
              <el-button type="primary" plain @click="showBack = true">
                翻转查看背面
              </el-button>
            </div>
          </div>

          <div v-else class="mt-4 space-y-4" data-testid="card-back">
            <div class="grid gap-3 md:grid-cols-2">
              <div class="rounded-xl border border-blue-100 bg-blue-50/60 p-4">
                <div class="text-xs font-semibold text-blue-700">用户原话</div>
                <div class="mt-2 text-sm leading-relaxed text-slate-800">
                  <LearnerMarkdown v-if="selectedCard.back.userWords" :source="selectedCard.back.userWords" />
                  <template v-else>暂无用户原话</template>
                </div>
              </div>
              <div class="rounded-xl border border-emerald-100 bg-emerald-50/60 p-4">
                <div class="text-xs font-semibold text-emerald-700">AI 纠正</div>
                <div class="mt-2 text-sm leading-relaxed text-slate-800">
                  <LearnerMarkdown v-if="selectedCard.back.aiNote" :source="selectedCard.back.aiNote" />
                  <template v-else>暂无 AI 纠正</template>
                </div>
              </div>
            </div>

            <div class="rounded-xl border border-slate-200 p-4">
              <h4 class="text-xs font-semibold text-slate-500">标准说法</h4>
              <div class="mt-2 text-sm leading-relaxed text-slate-800">
                <LearnerMarkdown v-if="selectedCard.back.standard" :source="selectedCard.back.standard" />
                <template v-else>暂无标准说法</template>
              </div>
            </div>

            <div class="rounded-xl border border-slate-200 p-4">
              <h4 class="text-xs font-semibold text-slate-500">因果链</h4>
              <ol
                v-if="selectedCard.back.causalChain.length > 0"
                class="mt-3 space-y-2"
              >
                <li
                  v-for="(step, index) in selectedCard.back.causalChain"
                  :key="index"
                  class="flex items-start gap-2.5 text-sm leading-relaxed text-slate-800"
                >
                  <span class="mt-0.5 flex h-5 w-5 shrink-0 items-center justify-center rounded-full bg-blue-100 text-[11px] font-semibold text-blue-700">
                    {{ index + 1 }}
                  </span>
                  <LearnerMarkdown v-if="step" class="min-w-0 flex-1" :source="step" />
                </li>
              </ol>
              <p v-else class="mt-2 text-sm text-slate-400">暂无因果链步骤</p>
            </div>

            <MermaidDiagram :code="selectedCard.back.diagram" title="关键图" />

            <div class="grid gap-3 md:grid-cols-2">
              <div class="rounded-xl border border-rose-100 bg-rose-50/40 p-4">
                <h4 class="text-xs font-semibold text-rose-700">常见误区</h4>
                <div class="mt-2 text-sm leading-relaxed text-slate-800">
                  <LearnerMarkdown v-if="selectedCard.back.misconception" :source="selectedCard.back.misconception" />
                  <template v-else>暂无误区对比</template>
                </div>
              </div>
              <div class="rounded-xl border border-emerald-100 bg-emerald-50/40 p-4">
                <h4 class="text-xs font-semibold text-emerald-700">实际情况</h4>
                <div class="mt-2 text-sm leading-relaxed text-slate-800">
                  <LearnerMarkdown v-if="selectedCard.back.reality" :source="selectedCard.back.reality" />
                  <template v-else>暂无实际情况</template>
                </div>
              </div>
            </div>

            <div class="rounded-xl border border-slate-200 p-4">
              <h4 class="text-xs font-semibold text-slate-500">同类题识别信号</h4>
              <div
                v-if="selectedCard.back.signals.length > 0"
                class="mt-3 flex flex-wrap gap-2"
              >
                <div
                  v-for="(signal, index) in selectedCard.back.signals"
                  :key="index"
                  class="w-fit max-w-full min-w-0 rounded-lg border border-amber-200 bg-amber-50 px-2.5 py-1.5 text-xs leading-relaxed text-amber-900"
                >
                  <LearnerMarkdown v-if="signal" :source="signal" />
                </div>
              </div>
              <p v-else class="mt-2 text-sm text-slate-400">暂无同类题信号</p>
            </div>

            <div
              v-if="selectedCard.relatedPoints.length > 0"
              class="rounded-xl border border-slate-200 p-4"
            >
              <h4 class="text-xs font-semibold text-slate-500">关联知识点</h4>
              <p class="mt-1 text-xs text-slate-400">
                点击已有卡片的知识点标签，可直接定位到那张卡片；暂无卡片的知识点仅展示摘要，不会跳转。
              </p>
              <div class="mt-3 flex flex-wrap gap-2">
                <button
                  v-for="point in selectedCard.relatedPoints"
                  :key="point.id"
                  type="button"
                  :data-testid="`related-point-${point.id}`"
                  :disabled="!point.hasCard || point.cardId === null"
                  :title="point.hasCard ? '定位到这张知识卡片' : '该关联知识点还没有卡片'"
                  class="inline-flex items-center gap-1.5 rounded-lg border px-2.5 py-1.5 text-left text-xs transition-colors"
                  :class="
                    point.hasCard && point.cardId !== null
                      ? 'border-blue-200 bg-blue-50 text-blue-700 hover:border-blue-300 hover:bg-blue-100'
                      : 'cursor-default border-slate-200 bg-slate-50 text-slate-500'
                  "
                  @click="openRelatedPointCard(point)"
                >
                  <span class="font-medium">{{ point.name }}</span>
                  <span class="text-[11px] opacity-70">
                    {{ statusLabel(point.status) }} · {{ point.hasCard ? '查看卡片' : '暂无卡片' }}
                  </span>
                </button>
              </div>
            </div>

            <div class="border-t border-slate-100 pt-3 text-xs text-slate-400">
              创建于 {{ formatTime(selectedCard.createdAt) }} · 更新于 {{ formatTime(selectedCard.updatedAt) }}
            </div>
          </div>
        </template>

        <div
          v-else
          class="flex min-h-[430px] flex-col items-center justify-center px-6 text-center"
        >
          <el-icon :size="38" class="mb-3 text-slate-300"><Collection /></el-icon>
          <h3 class="text-base font-semibold text-slate-700">
            {{ keyword || domainFilter !== 'all' ? '没有匹配的知识卡片' : '还没有知识卡片' }}
          </h3>
          <p class="mt-2 max-w-md text-sm leading-relaxed text-slate-400">
            {{
              keyword || domainFilter !== 'all'
                ? '换个关键词或领域试试，或者清空筛选查看全部卡片。'
                : '从状态为「新学会」或「已掌握」的知识点开始，先生成预览，确认后再保存。'
            }}
          </p>
          <div class="mt-4 flex flex-wrap justify-center gap-2">
            <el-button v-if="keyword || domainFilter !== 'all'" @click="clearFilters()">清空筛选</el-button>
            <el-button type="primary" :icon="Plus" @click="openPreviewDrawer()">
              生成知识卡片
            </el-button>
          </div>
        </div>
      </section>
    </div>

    <CardPreviewDrawer
      v-model="drawerVisible"
      :candidates="candidates"
      :initial-point-ids="pendingPointIds"
      :session-id="pendingSessionId"
      @saved="handleSaved"
    />
  </div>
</template>
