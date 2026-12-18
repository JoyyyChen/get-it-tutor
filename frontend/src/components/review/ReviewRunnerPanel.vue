<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import MermaidDiagram from '@/components/cards/MermaidDiagram.vue'
import LearnerMarkdown from '@/components/markdown/LearnerMarkdown.vue'
import {
  markReviewBlockedApi,
  submitReviewAnswerApi,
  unlockReviewStageApi
} from '@/api/review'
import type { PointStatus } from '@/types/session'
import type { ReviewItem, ReviewOutcome, SubmitReviewResponse } from '@/types/review'

const props = defineProps<{
  queue: ReviewItem[]
}>()

const emit = defineEmits<{
  (e: 'close'): void
}>()

const router = useRouter()

const items = ref<ReviewItem[]>([])
const index = ref(0)
const answer = ref('')
const busy = ref(false)
const outcome = ref<SubmitReviewResponse | null>(null)
const previousStatus = ref<PointStatus | null>(null)
const previousBox = ref<number | null>(null)

const STATUS_LABELS: Record<string, string> = {
  unknown: '未知',
  in_progress: '学习中',
  learned: '新学会',
  mastered: '已掌握',
  parked: '已搁置',
  blocked: '卡住'
}

const RESULT_LABELS: Record<ReviewOutcome, string> = {
  solid: '答对',
  rusty: '看了提示才想起',
  forgotten: '遗忘后能复述',
  blocked: '重讲后仍不能复述，已记为卡住'
}

const steps = [
  { stage: 1, label: '一阶场景回忆' },
  { stage: 2, label: '二阶图解误区提示' },
  { stage: 3, label: '三阶完整背面重讲' }
]

watch(
  () => props.queue,
  (queue) => {
    items.value = queue.map((item) => ({ ...item }))
    index.value = 0
    answer.value = ''
    outcome.value = null
    previousStatus.value = null
    previousBox.value = null
  },
  { immediate: true }
)

const current = computed(() => items.value[index.value] ?? null)
const stage = computed(() => current.value?.stage ?? 1)
const completed = computed(() => current.value?.status === 'completed' || outcome.value?.completed === true)
const showHint = computed(() => !!current.value && (stage.value >= 2 || completed.value))
const showBack = computed(() => !!current.value && (stage.value >= 3 || completed.value))
const diagramCode = computed(() => {
  if (!current.value || !showHint.value) return ''
  if (showBack.value) return current.value.fullBack?.diagram || current.value.stage2Hint?.diagram || ''
  return current.value.stage2Hint?.diagram || ''
})
const hasNext = computed(() => index.value < items.value.length - 1)

function statusLabel(status: string | null | undefined): string {
  if (!status) return '未知'
  return STATUS_LABELS[status] || status
}

function resultLabel(result: ReviewOutcome | null): string {
  if (!result) return '已记录'
  return RESULT_LABELS[result]
}

function formatNextDate(value: string | null, blocked: boolean): string {
  if (!value) return blocked ? '已移出到期安排' : '未安排'
  return value
}

function extractError(err: unknown, fallback: string): string {
  if (typeof err === 'object' && err !== null) {
    const maybe = err as { response?: { data?: { message?: string } }; message?: string }
    if (maybe.response?.data?.message) return maybe.response.data.message
    if (maybe.message) return maybe.message
  }
  return fallback
}

function rememberSnapshot() {
  previousStatus.value = current.value?.pointStatus ?? null
  previousBox.value = current.value?.box ?? null
}

function applyItem(item: ReviewItem) {
  items.value[index.value] = item
}

async function submitAnswer() {
  if (!current.value || busy.value || completed.value) return
  if (!answer.value.trim()) {
    ElMessage.warning('作答内容不能为空')
    return
  }
  busy.value = true
  rememberSnapshot()
  try {
    const response = await submitReviewAnswerApi(current.value.id, { answer: answer.value.trim() })
    applyItem(response.item)
    outcome.value = response.completed ? response : null
    if (response.completed) {
      answer.value = ''
    }
  } catch (err: unknown) {
    ElMessage.error(extractError(err, '提交复习作答失败'))
  } finally {
    busy.value = false
  }
}

async function unlock() {
  if (!current.value || busy.value || completed.value) return
  busy.value = true
  try {
    const item = await unlockReviewStageApi(current.value.id)
    applyItem(item)
    answer.value = ''
    outcome.value = null
  } catch (err: unknown) {
    ElMessage.error(extractError(err, '解锁下一阶失败'))
  } finally {
    busy.value = false
  }
}

async function markBlocked() {
  if (!current.value || busy.value || completed.value) return
  busy.value = true
  rememberSnapshot()
  try {
    const response = await markReviewBlockedApi(current.value.id)
    applyItem(response.item)
    outcome.value = response
    answer.value = ''
  } catch (err: unknown) {
    ElMessage.error(extractError(err, '标记卡住失败'))
  } finally {
    busy.value = false
  }
}

function nextItem() {
  if (!hasNext.value) return
  index.value += 1
  answer.value = ''
  outcome.value = null
  previousStatus.value = null
  previousBox.value = null
}

function goWorkspace() {
  void router.push('/workspace')
}
</script>

<template>
  <div v-if="current" class="space-y-4" data-testid="review-runner">
    <div class="bg-white border border-slate-200 rounded-2xl p-5 shadow-sm space-y-4">
      <div class="flex flex-wrap items-start justify-between gap-3">
        <div>
          <div class="text-xs font-semibold text-indigo-600 mb-1">
            第 {{ index + 1 }} / {{ items.length }} 项
          </div>
          <h2 class="text-lg font-semibold text-slate-900">
            <LearnerMarkdown inline :source="current.title" />
          </h2>
          <p class="text-sm text-slate-500 mt-1">
            {{ current.pointName }} · Box {{ current.box }} · 间隔 {{ current.intervalDays }} 天
          </p>
        </div>
        <el-button data-testid="review-back-board" @click="emit('close')">返回看板</el-button>
      </div>

      <div class="grid grid-cols-1 md:grid-cols-3 gap-2">
        <div
          v-for="step in steps"
          :key="step.stage"
          class="rounded-xl border px-3 py-2 text-xs"
          :class="
            stage > step.stage || completed
              ? 'border-emerald-200 bg-emerald-50 text-emerald-800'
              : stage === step.stage
                ? 'border-indigo-300 bg-indigo-50 text-indigo-800'
                : 'border-slate-200 bg-slate-50 text-slate-400'
          "
        >
          {{ step.label }}
        </div>
      </div>
    </div>

    <div
      v-if="outcome?.completed"
      class="rounded-2xl border p-5 space-y-3"
      :class="outcome.blocked ? 'border-rose-200 bg-rose-50' : 'border-emerald-200 bg-emerald-50'"
      data-testid="review-result-banner"
    >
      <div class="text-base font-semibold text-slate-900">
        {{ resultLabel(outcome.result) }}
      </div>
      <div class="grid grid-cols-1 md:grid-cols-3 gap-3 text-sm text-slate-700">
        <div>
          <div class="text-xs text-slate-500">最新盒子</div>
          <div class="font-medium">
            <template v-if="previousBox != null && previousBox !== current.box">
              盒子 {{ previousBox }} → {{ current.box }}
            </template>
            <template v-else>盒子 {{ current.box }} · 间隔 {{ current.intervalDays }} 天</template>
          </div>
        </div>
        <div>
          <div class="text-xs text-slate-500">掌握状态</div>
          <div class="font-medium">
            <template v-if="previousStatus && previousStatus !== current.pointStatus">
              {{ statusLabel(previousStatus) }} → {{ statusLabel(current.pointStatus) }}
            </template>
            <template v-else>{{ statusLabel(current.pointStatus) }}</template>
          </div>
        </div>
        <div>
          <div class="text-xs text-slate-500">下次复习</div>
          <div class="font-medium">{{ formatNextDate(current.nextReviewDate, outcome.blocked) }}</div>
        </div>
      </div>
      <div class="flex flex-wrap gap-2">
        <el-button v-if="hasNext" type="primary" data-testid="review-next" @click="nextItem">下一项</el-button>
        <el-button data-testid="review-back-board-after" @click="emit('close')">返回看板</el-button>
        <el-button
          v-if="outcome.blocked"
          type="danger"
          plain
          data-testid="review-go-workspace"
          @click="goWorkspace"
        >
          前往辅导工作台重学
        </el-button>
      </div>
    </div>

    <div
      class="bg-white border border-slate-200 rounded-2xl p-5 shadow-sm space-y-4"
      data-testid="review-front"
    >
      <div class="text-xs font-semibold text-slate-500">正面场景题</div>
      <div class="text-sm leading-relaxed text-slate-800">
        <LearnerMarkdown v-if="current.front" :source="current.front" />
      </div>
    </div>

    <div
      v-if="showHint && !showBack"
      class="bg-white border border-amber-200 rounded-2xl p-5 shadow-sm space-y-4"
      data-testid="review-stage2"
    >
      <div>
        <div class="text-xs font-semibold text-amber-700 mb-2">原来的误区</div>
        <div class="text-sm leading-relaxed text-slate-800">
          <LearnerMarkdown v-if="current.stage2Hint?.misconception" :source="current.stage2Hint.misconception" />
          <template v-else>这张卡片没有记录原误区</template>
        </div>
      </div>
      <MermaidDiagram :code="diagramCode" title="关键图" />
    </div>

    <div
      v-if="showBack && current.fullBack"
      class="bg-white border border-slate-200 rounded-2xl p-5 shadow-sm space-y-4"
      data-testid="review-full-back"
    >
      <div class="text-xs font-semibold text-slate-500">完整背面</div>
      <div>
        <div class="text-xs font-semibold text-slate-700 mb-1">标准说法</div>
        <div class="text-sm leading-relaxed text-slate-800">
          <LearnerMarkdown v-if="current.fullBack.standard" :source="current.fullBack.standard" />
        </div>
      </div>
      <div v-if="current.fullBack.causalChain.length">
        <div class="text-xs font-semibold text-slate-700 mb-1">因果链</div>
        <ol class="list-decimal pl-5 text-sm text-slate-800 space-y-1">
          <li v-for="(step, stepIndex) in current.fullBack.causalChain" :key="stepIndex">
            <LearnerMarkdown v-if="step" :source="step" />
          </li>
        </ol>
      </div>
      <MermaidDiagram :code="diagramCode" title="关键图" />
      <div class="grid grid-cols-1 md:grid-cols-2 gap-3 text-sm">
        <div class="rounded-xl bg-amber-50 border border-amber-100 p-3">
          <div class="text-xs font-semibold text-amber-700 mb-1">原来的误区</div>
          <div class="text-slate-800">
            <LearnerMarkdown v-if="current.fullBack.misconception" :source="current.fullBack.misconception" />
            <template v-else>未记录</template>
          </div>
        </div>
        <div class="rounded-xl bg-emerald-50 border border-emerald-100 p-3">
          <div class="text-xs font-semibold text-emerald-700 mb-1">真实情况</div>
          <div class="text-slate-800">
            <LearnerMarkdown v-if="current.fullBack.reality" :source="current.fullBack.reality" />
            <template v-else>未记录</template>
          </div>
        </div>
      </div>
      <div v-if="current.fullBack.signals.length" class="flex flex-wrap gap-2">
        <div
          v-for="signal in current.fullBack.signals"
          :key="signal"
          class="w-fit max-w-full min-w-0 rounded-lg border border-amber-200 bg-amber-50 px-2.5 py-1.5 text-xs leading-relaxed text-amber-900"
        >
          <LearnerMarkdown v-if="signal" :source="signal" />
        </div>
      </div>
      <div class="rounded-xl border border-slate-200 bg-slate-50 p-3 space-y-2 text-sm">
        <div>
          <div class="text-xs font-semibold text-slate-500">你当时的原话</div>
          <div class="text-slate-800" data-testid="review-user-words">
            <LearnerMarkdown v-if="current.fullBack.userWords" :source="current.fullBack.userWords" />
            <template v-else>还没有保存原话</template>
          </div>
        </div>
        <div>
          <div class="text-xs font-semibold text-slate-500">AI 纠正</div>
          <div class="text-slate-800" data-testid="review-ai-note">
            <LearnerMarkdown v-if="current.fullBack.aiNote" :source="current.fullBack.aiNote" />
            <template v-else>还没有纠正笔记</template>
          </div>
        </div>
      </div>
    </div>

    <div
      v-if="showBack && !completed && current.walkthrough"
      class="rounded-2xl border border-indigo-200 bg-indigo-50 p-5"
      data-testid="review-walkthrough"
    >
      <div class="text-xs font-semibold text-indigo-700 mb-2">因果链带练</div>
      <div class="text-sm leading-relaxed text-slate-800">
        <LearnerMarkdown :source="current.walkthrough" />
      </div>
    </div>

    <div
      v-if="!completed && current.feedback"
      class="rounded-2xl border border-amber-200 bg-amber-50 p-5 space-y-2"
      data-testid="review-feedback"
    >
      <div class="text-sm font-semibold text-slate-900">这次还没对上，可以补充后再交，或进入下一阶。</div>
      <LearnerMarkdown
        v-if="current.feedback.feedback"
        class="text-sm text-slate-700"
        :source="current.feedback.feedback"
      />
      <div class="grid grid-cols-1 md:grid-cols-2 gap-3 text-xs">
        <div v-if="current.feedback.matchedPoints.length">
          <div class="font-semibold text-emerald-700 mb-1">答对要点</div>
          <ul class="list-disc pl-4 text-slate-700 space-y-1">
            <li v-for="point in current.feedback.matchedPoints" :key="point">
              <LearnerMarkdown v-if="point" :source="point" />
            </li>
          </ul>
        </div>
        <div v-if="current.feedback.missingPoints.length">
          <div class="font-semibold text-amber-700 mb-1">遗漏要点</div>
          <ul class="list-disc pl-4 text-slate-700 space-y-1">
            <li v-for="point in current.feedback.missingPoints" :key="point">
              <LearnerMarkdown v-if="point" :source="point" />
            </li>
          </ul>
        </div>
      </div>
    </div>

    <div v-if="!completed" class="bg-white border border-slate-200 rounded-2xl p-5 shadow-sm space-y-3">
      <el-input
        v-model="answer"
        type="textarea"
        :rows="4"
        :placeholder="stage === 3 ? '用自己的话把这条因果链复述一遍' : '先不看背面，用自己的话写出触发条件和结果'"
        data-testid="review-answer"
      />
      <div class="flex flex-wrap gap-2">
        <el-button
          type="primary"
          :loading="busy"
          data-testid="review-submit"
          @click="submitAnswer"
        >
          {{ stage === 1 ? '提交检验' : stage === 2 ? '借助提示提交作答' : '提交复述' }}
        </el-button>
        <el-button
          v-if="stage < 3"
          :disabled="busy"
          data-testid="review-unlock"
          @click="unlock"
        >
          {{ stage === 1 ? '查看提示（进入第二阶）' : '还是想不起来（进入第三阶重讲）' }}
        </el-button>
        <el-button
          v-if="stage === 3"
          type="danger"
          plain
          :disabled="busy"
          data-testid="review-mark-blocked"
          @click="markBlocked"
        >
          还是没懂，记为卡住
        </el-button>
      </div>
    </div>
  </div>

  <div v-else class="bg-white border border-dashed border-slate-300 rounded-2xl p-8 text-center text-sm text-slate-500">
    这次没有可复习的卡片。
    <div class="mt-3">
      <el-button @click="emit('close')">返回看板</el-button>
    </div>
  </div>
</template>
