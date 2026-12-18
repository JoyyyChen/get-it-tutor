<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { Refresh, Search } from '@element-plus/icons-vue'
import { getReviewBoardApi, listReviewLogsApi, startReviewApi } from '@/api/review'
import ReviewRunnerPanel from '@/components/review/ReviewRunnerPanel.vue'
import LearnerMarkdown from '@/components/markdown/LearnerMarkdown.vue'
import type { ReviewBoard, ReviewItem, ReviewLog } from '@/types/review'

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
  { value: '', label: '全部领域' },
  ...Object.entries(DOMAIN_LABELS).map(([value, label]) => ({ value, label }))
]

const STATUS_LABELS: Record<string, string> = {
  learned: '新学会',
  mastered: '已掌握',
  in_progress: '学习中',
  parked: '已搁置',
  blocked: '卡住',
  unknown: '未知'
}

const RESULT_LABELS: Record<string, string> = {
  solid: '答对',
  rusty: '看了提示才想起',
  forgotten: '遗忘',
  blocked: '卡住'
}

const board = ref<ReviewBoard | null>(null)
const logs = ref<ReviewLog[]>([])
const loading = ref(false)
const starting = ref(false)
const keyword = ref('')
const domain = ref('')
const selectedIds = ref<number[]>([])
const queue = ref<ReviewItem[]>([])

const visibleDueCards = computed(() => {
  if (!board.value) return []
  return [...board.value.urgent, ...board.value.due]
})

const maxDomainCount = computed(() => {
  if (!board.value) return 0
  return board.value.byDomain.reduce((max, item) => Math.max(max, item.dueCount), 0)
})

const latestLog = computed(() => logs.value[0] ?? null)
const running = computed(() => queue.value.length > 0)

function statusLabel(status: string | null | undefined): string {
  if (!status) return '未知'
  return STATUS_LABELS[status] || status
}

function resultLabel(result: string | null | undefined): string {
  if (!result) return '未记录'
  return RESULT_LABELS[result] || result
}

function domainLabel(value: string): string {
  return DOMAIN_LABELS[value] || value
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

function isSelected(cardId: number): boolean {
  return selectedIds.value.includes(cardId)
}

function toggleSelected(cardId: number, checked: string | number | boolean) {
  if (checked === true) {
    if (!selectedIds.value.includes(cardId)) selectedIds.value = [...selectedIds.value, cardId]
    return
  }
  selectedIds.value = selectedIds.value.filter((id) => id !== cardId)
}

async function loadBoard() {
  loading.value = true
  try {
    const [nextBoard, nextLogs] = await Promise.all([
      getReviewBoardApi({
        domain: domain.value || undefined,
        keyword: keyword.value
      }),
      listReviewLogsApi(20)
    ])
    board.value = nextBoard
    logs.value = nextLogs.logs
    const visible = new Set(visibleDueCards.value.map((card) => card.cardId))
    selectedIds.value = selectedIds.value.filter((id) => visible.has(id))
  } catch (err: unknown) {
    ElMessage.error(extractError(err, '加载复习看板失败'))
  } finally {
    loading.value = false
  }
}

async function startCards(cardIds: number[]) {
  const unique = [...new Set(cardIds)]
  if (unique.length === 0) {
    ElMessage.warning('请至少选择 1 张卡片')
    return
  }
  const limited = unique.slice(0, 20)
  if (unique.length > 20) {
    ElMessage.warning('一次最多复习 20 张，已带上前 20 张')
  }
  starting.value = true
  try {
    const response = await startReviewApi({ cardIds: limited })
    queue.value = response.items
  } catch (err: unknown) {
    ElMessage.error(extractError(err, '开始复习失败'))
  } finally {
    starting.value = false
  }
}

async function closeRunner() {
  queue.value = []
  if (route.query.cardId != null) {
    await router.replace({ path: '/review' })
  }
  await loadBoard()
}

function barWidth(count: number): string {
  if (maxDomainCount.value <= 0 || count <= 0) return '0%'
  return `${Math.max(8, Math.round((count / maxDomainCount.value) * 100))}%`
}

watch(
  () => route.query.cardId,
  (value) => {
    const cardId = parseQueryId(value)
    if (cardId == null || running.value) return
    void startCards([cardId])
  }
)

onMounted(async () => {
  await loadBoard()
  const cardId = parseQueryId(route.query.cardId)
  if (cardId != null) {
    await startCards([cardId])
  }
})
</script>

<template>
  <div class="mx-auto max-w-[1440px] space-y-5">
    <ReviewRunnerPanel v-if="running" :queue="queue" @close="closeRunner" />

    <template v-else>
      <section class="rounded-2xl border border-slate-200 bg-white p-5 shadow-sm space-y-4">
        <div class="flex flex-wrap items-start justify-between gap-4">
          <div>
            <div class="inline-flex items-center rounded-full bg-indigo-50 px-3 py-1 text-xs font-semibold text-indigo-700">
              间隔复习
            </div>
            <h2 class="mt-2 text-xl font-semibold text-slate-900">按遗忘曲线把学会的卡片再过一遍</h2>
            <p class="mt-1.5 max-w-3xl text-sm leading-relaxed text-slate-500">
              第一阶只看场景题，第二阶才给关键图和原来的误区，第三阶才打开完整背面。每做完一张就立刻保存。
            </p>
          </div>
          <el-button :icon="Refresh" plain :loading="loading" data-testid="review-refresh" @click="loadBoard">
            刷新
          </el-button>
        </div>

        <div class="grid grid-cols-2 gap-3 lg:grid-cols-4">
          <div class="rounded-xl bg-indigo-50 px-4 py-3" data-testid="review-due-count">
            <div class="text-xs text-indigo-700">今日待复习</div>
            <div class="mt-1 text-2xl font-semibold text-slate-900">{{ board?.dueTodayCount ?? 0 }}</div>
            <div v-if="domain || keyword.trim()" class="text-[11px] text-slate-500">
              当前筛选 {{ board?.filteredDueCount ?? 0 }} 张
            </div>
          </div>
          <div class="rounded-xl bg-rose-50 px-4 py-3">
            <div class="text-xs text-rose-700">急需巩固</div>
            <div class="mt-1 text-2xl font-semibold text-slate-900">{{ board?.urgent.length ?? 0 }}</div>
          </div>
          <div class="rounded-xl bg-amber-50 px-4 py-3">
            <div class="text-xs text-amber-700">到期</div>
            <div class="mt-1 text-2xl font-semibold text-slate-900">{{ board?.due.length ?? 0 }}</div>
          </div>
          <div class="rounded-xl bg-emerald-50 px-4 py-3">
            <div class="text-xs text-emerald-700">最近完成</div>
            <div class="mt-1 text-sm font-semibold text-slate-900">
              {{ latestLog ? resultLabel(latestLog.result) : '暂无' }}
            </div>
            <div class="truncate text-[11px] text-slate-500">
              {{ latestLog?.pointName || '完成一张后会出现在这里' }}
            </div>
          </div>
        </div>

        <div class="flex flex-wrap gap-2">
          <el-input
            v-model="keyword"
            class="min-w-[200px] flex-1"
            clearable
            placeholder="搜索标题、场景或知识点"
            data-testid="review-keyword"
            @keyup.enter="loadBoard"
            @clear="loadBoard"
          >
            <template #prefix>
              <el-icon><Search /></el-icon>
            </template>
          </el-input>
          <el-select
            v-model="domain"
            class="w-44"
            data-testid="review-domain-filter"
            @change="loadBoard"
          >
            <el-option
              v-for="item in domainOptions"
              :key="item.value || 'all'"
              :label="item.label"
              :value="item.value"
            />
          </el-select>
          <el-button type="primary" plain :loading="starting" data-testid="review-start-selected" @click="startCards(selectedIds)">
            复习勾选的卡片
          </el-button>
          <el-button
            type="primary"
            :loading="starting"
            :disabled="visibleDueCards.length === 0"
            data-testid="review-start-all"
            @click="startCards(visibleDueCards.map((card) => card.cardId))"
          >
            一键复习当前到期
          </el-button>
          <el-button
            v-if="board?.activeItems.length"
            plain
            data-testid="review-resume-active"
            @click="startCards(board.activeItems.map((item) => item.cardId))"
          >
            继续未完成（{{ board.activeItems.length }}）
          </el-button>
        </div>
      </section>

      <section
        class="rounded-2xl border border-slate-200 bg-white p-5 shadow-sm space-y-3"
        data-testid="review-domain-summary"
        v-loading="loading"
      >
        <div class="flex flex-wrap items-end justify-between gap-2">
          <h3 class="text-base font-semibold text-slate-900">按领域汇总</h3>
          <p class="text-xs text-slate-500">同一卡片涉及多个领域时会在对应领域分别计入，今日待复习数仍按卡片去重。</p>
        </div>
        <div class="space-y-2">
          <div v-for="item in board?.byDomain || []" :key="item.domain" class="grid grid-cols-[7rem_minmax(0,1fr)_auto] items-center gap-3 text-sm">
            <div class="text-slate-700">{{ item.label || domainLabel(item.domain) }}</div>
            <div class="h-2 rounded-full bg-slate-100">
              <div class="h-2 rounded-full bg-indigo-500" :style="{ width: barWidth(item.dueCount) }" />
            </div>
            <div class="text-xs text-slate-500">到期 {{ item.dueCount }} · 急需 {{ item.urgentCount }}</div>
          </div>
        </div>
      </section>

      <div class="grid grid-cols-1 gap-5 xl:grid-cols-2">
        <section class="rounded-2xl border border-rose-200 bg-white p-5 shadow-sm" data-testid="review-urgent-list">
          <h3 class="text-base font-semibold text-slate-900">急需巩固</h3>
          <p class="mt-1 text-xs text-slate-500">新学会，或上次是看提示才想起、遗忘后重讲才记住的卡片。</p>
          <div v-if="!board?.urgent.length" class="mt-4 rounded-xl border border-dashed border-slate-200 px-4 py-8 text-center text-sm text-slate-400">
            今天没有急需巩固的卡片
          </div>
          <div v-else class="mt-4 space-y-2">
            <label
              v-for="card in board.urgent"
              :key="card.cardId"
              class="flex items-start gap-3 rounded-xl border border-slate-200 px-3 py-3 hover:border-rose-200"
            >
              <el-checkbox
                :model-value="isSelected(card.cardId)"
                data-testid="review-card-checkbox"
                @change="(checked: string | number | boolean) => toggleSelected(card.cardId, checked)"
              />
              <div class="min-w-0 flex-1">
                <div class="font-medium text-slate-900">
                  <LearnerMarkdown inline :source="card.title" />
                </div>
                <div class="mt-1 text-xs text-slate-500">
                  {{ card.pointName }} · {{ statusLabel(card.pointStatus) }} · Box {{ card.box }} · 间隔 {{ card.intervalDays }} 天
                </div>
                <div class="mt-2 flex flex-wrap gap-1">
                  <el-tag v-for="item in card.domains" :key="item" size="small" effect="plain">{{ domainLabel(item) }}</el-tag>
                </div>
              </div>
              <el-button size="small" type="primary" plain @click.prevent="startCards([card.cardId])">复习</el-button>
            </label>
          </div>
        </section>

        <section class="rounded-2xl border border-amber-200 bg-white p-5 shadow-sm" data-testid="review-due-list">
          <h3 class="text-base font-semibold text-slate-900">到期</h3>
          <p class="mt-1 text-xs text-slate-500">已经掌握、最近一次也不是靠提示才想起的到期卡片。</p>
          <div v-if="!board?.due.length" class="mt-4 rounded-xl border border-dashed border-slate-200 px-4 py-8 text-center text-sm text-slate-400">
            今天没有这类到期卡片
          </div>
          <div v-else class="mt-4 space-y-2">
            <label
              v-for="card in board.due"
              :key="card.cardId"
              class="flex items-start gap-3 rounded-xl border border-slate-200 px-3 py-3 hover:border-amber-200"
            >
              <el-checkbox
                :model-value="isSelected(card.cardId)"
                @change="(checked: string | number | boolean) => toggleSelected(card.cardId, checked)"
              />
              <div class="min-w-0 flex-1">
                <div class="font-medium text-slate-900">
                  <LearnerMarkdown inline :source="card.title" />
                </div>
                <div class="mt-1 text-xs text-slate-500">
                  {{ card.pointName }} · {{ statusLabel(card.pointStatus) }} · Box {{ card.box }} · {{ card.nextReviewDate || '到期日未记录' }}
                </div>
              </div>
              <el-button size="small" plain @click.prevent="startCards([card.cardId])">复习</el-button>
            </label>
          </div>
        </section>
      </div>

      <div class="grid grid-cols-1 gap-5 xl:grid-cols-2">
        <section class="rounded-2xl border border-slate-200 bg-white p-5 shadow-sm" data-testid="review-uncarded">
          <div class="flex items-center justify-between gap-3">
            <h3 class="text-base font-semibold text-slate-900">已到期但还没制卡</h3>
            <el-button size="small" plain @click="router.push('/cards')">去制卡</el-button>
          </div>
          <p class="mt-1 text-xs text-slate-500">这些知识点不进入复习队列。</p>
          <div v-if="!board?.uncardedDuePoints.length" class="mt-4 text-sm text-slate-400">没有待制卡的到期知识点</div>
          <ul v-else class="mt-3 space-y-2 text-sm text-slate-700">
            <li v-for="point in board.uncardedDuePoints" :key="point.pointId">
              {{ point.name }} · {{ statusLabel(point.status) }}
            </li>
          </ul>
        </section>

        <section class="rounded-2xl border border-slate-200 bg-white p-5 shadow-sm" data-testid="review-unfinished">
          <div class="flex items-center justify-between gap-3">
            <h3 class="text-base font-semibold text-slate-900">还没学完的知识点</h3>
            <el-button size="small" plain @click="router.push('/workspace')">回工作台</el-button>
          </div>
          <p class="mt-1 text-xs text-slate-500">
            学习中、已搁置或卡住的知识点共 {{ board?.unfinishedPoints.count ?? 0 }} 个，不进入复习队列。
          </p>
          <ul v-if="board?.unfinishedPoints.points.length" class="mt-3 space-y-2 text-sm text-slate-700">
            <li v-for="point in board.unfinishedPoints.points" :key="point.pointId">
              {{ point.name }} · {{ statusLabel(point.status) }}
            </li>
          </ul>
        </section>
      </div>

      <section class="rounded-2xl border border-slate-200 bg-white p-5 shadow-sm" data-testid="review-logs">
        <h3 class="text-base font-semibold text-slate-900">最近复习</h3>
        <div v-if="!logs.length" class="mt-4 text-sm text-slate-400">还没有复习记录</div>
        <div v-else class="mt-3 divide-y divide-slate-100">
          <div v-for="log in logs" :key="log.id" class="flex flex-wrap items-center justify-between gap-2 py-3 text-sm">
            <div>
              <div class="font-medium text-slate-900">{{ log.pointName || '未命名知识点' }}</div>
              <div class="text-xs text-slate-500">
                {{ resultLabel(log.result) }}
                <template v-if="log.boxBefore != null && log.boxAfter != null">
                  · 盒子 {{ log.boxBefore }} → {{ log.boxAfter }}
                </template>
                <template v-if="log.statusBefore && log.statusAfter">
                  · {{ statusLabel(log.statusBefore) }} → {{ statusLabel(log.statusAfter) }}
                </template>
              </div>
            </div>
            <div class="text-xs text-slate-400">{{ log.reviewedAt?.replace('T', ' ').slice(0, 16) }}</div>
          </div>
        </div>
      </section>
    </template>
  </div>
</template>
