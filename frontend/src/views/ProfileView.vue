<script setup lang="ts">
import { onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import * as echarts from 'echarts'
import type { ECharts, EChartsOption } from 'echarts'
import { getDashboard } from '@/api/profile'
import type { PointStatus } from '@/types/session'
import type { ProfileDashboard, ProfileRadarSeries } from '@/types/profile'

const STATUS_COLORS: Record<PointStatus, string> = {
  unknown: '#94a3b8',
  in_progress: '#4f46e5',
  learned: '#2563eb',
  mastered: '#16a34a',
  parked: '#d97706',
  blocked: '#dc2626'
}

// 重叠时从下往上画，让绿色和蓝色留在上层。接口返回的序列顺序保持不变。
const DRAW_ORDER: PointStatus[] = [
  'unknown',
  'parked',
  'blocked',
  'in_progress',
  'learned',
  'mastered'
]

const router = useRouter()
const dashboard = ref<ProfileDashboard | null>(null)
const visibleStatuses = ref<PointStatus[]>([])
const loading = ref(false)
const errorMessage = ref('')
const chartRef = ref<HTMLDivElement | null>(null)

let chart: ECharts | null = null

function rgba(hex: string, alpha: number): string {
  const value = hex.replace('#', '')
  const red = Number.parseInt(value.slice(0, 2), 16)
  const green = Number.parseInt(value.slice(2, 4), 16)
  const blue = Number.parseInt(value.slice(4, 6), 16)
  return `rgba(${red}, ${green}, ${blue}, ${alpha})`
}

function buildOption(data: ProfileDashboard): EChartsOption {
  const selected = new Set(visibleStatuses.value)
  const byStatus = new Map<PointStatus, ProfileRadarSeries>(
    data.radar.series.map((series) => [series.status, series])
  )
  const polygons = DRAW_ORDER.flatMap((status) => {
    if (!selected.has(status)) return []
    const series = byStatus.get(status)
    if (!series) return []
    const color = STATUS_COLORS[status]
    return [{
      name: series.name,
      value: series.values,
      symbol: 'circle',
      symbolSize: 6,
      lineStyle: { color, width: 2, opacity: 1 },
      itemStyle: { color, opacity: 1 },
      areaStyle: { color: rgba(color, 0.18) }
    }]
  })

  return {
    tooltip: { trigger: 'item' },
    legend: { show: false },
    radar: {
      indicator: data.radar.axes.map((axis) => ({
        name: axis.name,
        max: data.radar.scaleMax
      })),
      radius: '65%',
      axisName: { color: '#334155', fontSize: 12 }
    },
    series: [{ type: 'radar', data: polygons }]
  }
}

function renderChart() {
  const data = dashboard.value
  const element = chartRef.value
  if (!data || !element) return
  if (!chart) {
    chart = echarts.init(element)
  }
  chart.setOption(buildOption(data), { notMerge: true })
}

function handleResize() {
  chart?.resize()
}

async function loadDashboard() {
  loading.value = true
  errorMessage.value = ''
  try {
    const result = await getDashboard()
    dashboard.value = result
    visibleStatuses.value = result.radar.series.map((series) => series.status)
  } catch {
    dashboard.value = null
    errorMessage.value = '档案汇总加载失败，请稍后重试'
  } finally {
    loading.value = false
  }
}

watch(visibleStatuses, () => {
  renderChart()
}, { deep: true, flush: 'post' })

onMounted(() => {
  window.addEventListener('resize', handleResize)
  loadDashboard()
})

onBeforeUnmount(() => {
  window.removeEventListener('resize', handleResize)
  chart?.dispose()
  chart = null
})
</script>

<template>
  <div v-loading="loading" class="mx-auto max-w-5xl space-y-5">
    <section
      v-if="errorMessage"
      class="rounded-2xl border border-rose-200 bg-white p-6 shadow-sm"
    >
      <p class="text-sm text-rose-700">{{ errorMessage }}</p>
      <el-button class="mt-4" type="primary" plain @click="loadDashboard">重试</el-button>
    </section>

    <template v-if="dashboard">
      <section
        v-if="!dashboard.initialized"
        data-testid="profile-onboarding-entry"
        class="flex flex-wrap items-center justify-between gap-3 rounded-2xl border border-blue-200 bg-blue-50 px-5 py-4"
      >
        <p class="text-sm leading-relaxed text-blue-950">
          还没有完成能力定级。下面的雷达和数量按你已有的学习记录计算，没有记录就是 0。
        </p>
        <el-button
          type="primary"
          data-testid="profile-onboarding-link"
          @click="router.push('/onboarding')"
        >
          前往定级
        </el-button>
      </section>

      <section class="grid grid-cols-2 gap-3 sm:grid-cols-4">
        <div class="rounded-2xl border border-slate-200 bg-white px-4 py-3 shadow-sm" data-testid="profile-card-count">
          <div class="text-xs text-slate-500">卡片出现次数</div>
          <div class="mt-1 text-2xl font-semibold text-slate-900">{{ dashboard.cardCount }}</div>
        </div>
        <div class="rounded-2xl border border-slate-200 bg-white px-4 py-3 shadow-sm" data-testid="profile-due-count">
          <div class="text-xs text-slate-500">今日待复习</div>
          <div class="mt-1 text-2xl font-semibold text-slate-900">{{ dashboard.dueTodayCount }}</div>
        </div>
        <div
          v-for="series in dashboard.radar.series"
          :key="series.status"
          class="rounded-2xl border border-slate-200 bg-white px-4 py-3 shadow-sm"
          :data-testid="`profile-status-${series.status}`"
        >
          <div class="flex items-center gap-2 text-xs text-slate-500">
            <span
              class="inline-block h-2.5 w-2.5 rounded-full"
              :style="{ backgroundColor: STATUS_COLORS[series.status] }"
            />
            {{ series.name }}
          </div>
          <div class="mt-1 text-2xl font-semibold text-slate-900">
            {{ dashboard.statusCounts[series.status] }}
          </div>
        </div>
      </section>

      <section class="rounded-2xl border border-slate-200 bg-white p-5 shadow-sm">
        <div class="flex flex-wrap items-end justify-between gap-3">
          <h2 class="text-base font-semibold text-slate-900">领域掌握分布</h2>
          <el-checkbox-group v-model="visibleStatuses" class="flex flex-wrap gap-x-4 gap-y-2">
            <el-checkbox
              v-for="series in dashboard.radar.series"
              :key="series.status"
              :value="series.status"
              :data-testid="`profile-toggle-${series.status}`"
            >
              <span class="inline-flex items-center gap-1.5 text-sm text-slate-700">
                <span
                  class="inline-block h-2.5 w-2.5 rounded-full"
                  :style="{ backgroundColor: STATUS_COLORS[series.status] }"
                />
                {{ series.name }}
              </span>
            </el-checkbox>
          </el-checkbox-group>
        </div>

        <div ref="chartRef" data-testid="profile-radar" class="mt-2 h-[380px] w-full" />
        <p data-testid="profile-radar-note" class="text-xs leading-relaxed text-slate-500">
          跨领域知识点会在每个领域各计一次，状态数量则按知识点计一次。
        </p>
      </section>
    </template>
  </div>
</template>
