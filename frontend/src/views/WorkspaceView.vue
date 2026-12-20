<script setup lang="ts">
import { computed, nextTick, onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { Plus, Refresh, VideoPlay } from '@element-plus/icons-vue'
import {
  blockSessionApi,
  confirmCheckpointApi,
  createSessionApi,
  getSessionApi,
  listSessionsApi,
  parkSessionApi,
  resumePointSessionApi,
  startQuizApi,
  streamExplainApi,
  submitFlashbackApi,
  submitQuizApi
} from '@/api/session'
import type {
  CheckpointConfirmRequest,
  DuplicateCandidate,
  PointStatus,
  QuizSubmitRequest,
  QuizSubmitResponse,
  SessionDetail,
  SessionPhase,
  SessionSummary,
  UnfinishedPoint
} from '@/types/session'
import FlashbackPanel from '@/components/workspace/FlashbackPanel.vue'
import DiagnosePanel from '@/components/workspace/DiagnosePanel.vue'
import QuizPanel from '@/components/workspace/QuizPanel.vue'
import LearnerMarkdown from '@/components/markdown/LearnerMarkdown.vue'

const WORKSPACE_SIDEBAR_COLLAPSED_KEY = 'git.workspaceSidebarCollapsed'

const route = useRoute()
const router = useRouter()

function readWorkspaceSidebarCollapsed(): boolean {
  try {
    return localStorage.getItem(WORKSPACE_SIDEBAR_COLLAPSED_KEY) === '1'
  } catch {
    return false
  }
}

const sidebarCollapsed = ref(readWorkspaceSidebarCollapsed())

function toggleWorkspaceSidebar() {
  sidebarCollapsed.value = !sidebarCollapsed.value
  try {
    localStorage.setItem(WORKSPACE_SIDEBAR_COLLAPSED_KEY, sidebarCollapsed.value ? '1' : '0')
  } catch {
    // 这次查看先切换；写不进去时，刷新后回到展开。
  }
}

const EXAMPLE_QUESTIONS = [
  'Redis BGSAVE 为什么不会瞬间把内存翻倍？',
  '短连接压测时出现大量 TIME_WAIT 端口耗尽是怎么回事？',
  'MySQL 可重复读（RR）下，光靠行锁为什么防不住幻读？'
]

const PHASES: { key: SessionPhase; label: string }[] = [
  { key: 'flashback', label: '1. 记忆闪回' },
  { key: 'diagnose', label: '2. 选择卡点' },
  { key: 'explain', label: '3. 分步拆解' },
  { key: 'quiz', label: '4. 迁移小测验' }
]

const sessions = ref<SessionSummary[]>([])
const unfinishedPoints = ref<UnfinishedPoint[]>([])
const currentSession = ref<SessionDetail | null>(null)
const listLoading = ref(false)
const actionLoading = ref(false)
const streaming = ref(false)
const streamingText = ref('')
const pendingUserMessage = ref('')

const newQuestion = ref('')
const explainInput = ref('')

const duplicateCandidates = ref<DuplicateCandidate[]>([])
const showDuplicateDialog = ref(false)
const lastQuizResult = ref<QuizSubmitResponse | null>(null)

const showParkDialog = ref(false)
const parkBreakpoint = ref('')

const showBlockDialog = ref(false)
const blockReason = ref('')
const blockBy = ref('')

const messagesContainer = ref<HTMLElement | null>(null)

const activePhaseIndex = computed(() => {
  if (!currentSession.value) return -1
  return PHASES.findIndex((p) => p.key === currentSession.value?.phase)
})

function statusLabel(status: PointStatus | string): string {
  const map: Record<string, string> = {
    unknown: '未知',
    in_progress: '学习中',
    learned: '新学会',
    mastered: '已掌握',
    parked: '已搁置',
    blocked: '前置卡住',
    active: '进行中',
    completed: '已完成'
  }
  return map[status] || status
}

function statusTagType(status: PointStatus | string): 'success' | 'warning' | 'danger' | 'info' | 'primary' {
  if (status === 'mastered' || status === 'completed') return 'success'
  if (status === 'learned' || status === 'in_progress' || status === 'active') return 'primary'
  if (status === 'parked') return 'warning'
  if (status === 'blocked') return 'danger'
  return 'info'
}

async function scrollToBottom() {
  await nextTick()
  if (messagesContainer.value) {
    messagesContainer.value.scrollTop = messagesContainer.value.scrollHeight
  }
}

async function refreshSidebar() {
  listLoading.value = true
  try {
    const data = await listSessionsApi()
    sessions.value = data.sessions
    unfinishedPoints.value = data.unfinishedPoints
  } catch (err: unknown) {
    ElMessage.error(extractError(err, '加载会话列表失败'))
  } finally {
    listLoading.value = false
  }
}

async function selectSession(sessionId: number) {
  actionLoading.value = true
  lastQuizResult.value = null
  showDuplicateDialog.value = false
  try {
    currentSession.value = await getSessionApi(sessionId)
    await router.replace({ query: { ...route.query, sessionId: String(sessionId) } })
    await scrollToBottom()
  } catch (err: unknown) {
    ElMessage.error(extractError(err, '加载会话详情失败'))
  } finally {
    actionLoading.value = false
  }
}

function startNewQuestionMode() {
  currentSession.value = null
  lastQuizResult.value = null
  showDuplicateDialog.value = false
  router.replace({ query: {} })
}

async function handleCreateSession(presetQuestion?: string) {
  const q = (presetQuestion ?? newQuestion.value).trim()
  if (!q) {
    ElMessage.warning('请输入你想弄懂的 CS 问题')
    return
  }
  actionLoading.value = true
  lastQuizResult.value = null
  try {
    const created = await createSessionApi(q)
    currentSession.value = created
    newQuestion.value = ''
    await router.replace({ query: { sessionId: String(created.id) } })
    await refreshSidebar()
    await scrollToBottom()
  } catch (err: unknown) {
    ElMessage.error(extractError(err, '创建辅导会话失败'))
  } finally {
    actionLoading.value = false
  }
}

async function handleResumePoint(pointId: number) {
  actionLoading.value = true
  lastQuizResult.value = null
  try {
    const resumed = await resumePointSessionApi(pointId)
    currentSession.value = resumed
    await router.replace({ query: { sessionId: String(resumed.id) } })
    await refreshSidebar()
    await scrollToBottom()
  } catch (err: unknown) {
    ElMessage.error(extractError(err, '恢复知识点学习失败'))
  } finally {
    actionLoading.value = false
  }
}

async function handleFlashbackDecision(decision: 'remembered' | 'forgot') {
  if (!currentSession.value) return
  actionLoading.value = true
  try {
    currentSession.value = await submitFlashbackApi(currentSession.value.id, decision)
    await refreshSidebar()
    await scrollToBottom()
  } catch (err: unknown) {
    ElMessage.error(extractError(err, '提交闪回决策失败'))
  } finally {
    actionLoading.value = false
  }
}

async function handleCheckpointConfirm(payload: CheckpointConfirmRequest) {
  if (!currentSession.value) return
  actionLoading.value = true
  try {
    const res = await confirmCheckpointApi(currentSession.value.id, payload)
    if (res.needsConfirmation) {
      duplicateCandidates.value = res.duplicateCandidates
      showDuplicateDialog.value = true
    } else {
      showDuplicateDialog.value = false
      duplicateCandidates.value = []
      currentSession.value = res.session
      await refreshSidebar()
      // Automatically stream step 1 immediately after confirming checkpoint
      await triggerExplainStream({ action: 'continue' }, '我已选定卡点，请开始第 1 步拆解。')
    }
  } catch (err: unknown) {
    ElMessage.error(extractError(err, '确认卡点失败'))
  } finally {
    actionLoading.value = false
  }
}

async function triggerExplainStream(
  payload: { userInput?: string; action?: 'continue' | 'confused' | 'rephrase' },
  displayUserText?: string
) {
  if (!currentSession.value || streaming.value) return
  const sessionId = currentSession.value.id
  streaming.value = true
  streamingText.value = ''
  pendingUserMessage.value =
    displayUserText ||
    payload.userInput ||
    (payload.action === 'confused'
      ? '没懂，请换个更简单的例子再讲一遍'
      : payload.action === 'rephrase'
        ? '请换个说法重新解释这一步'
        : '继续讲下一步')
  explainInput.value = ''
  await scrollToBottom()

  try {
    await streamExplainApi(sessionId, payload, {
      onDelta: (chunk) => {
        streamingText.value += chunk
        scrollToBottom()
      },
      onDone: async () => {
        // Reload persisted session from server to keep stepIndex & messages authoritative
        currentSession.value = await getSessionApi(sessionId)
        await refreshSidebar()
      },
      onError: (msg) => {
        ElMessage.error(msg)
      }
    })
  } catch (err: unknown) {
    ElMessage.error(extractError(err, '流式讲解请求失败'))
  } finally {
    streaming.value = false
    streamingText.value = ''
    pendingUserMessage.value = ''
    await scrollToBottom()
  }
}

async function handleSendExplainInput() {
  const text = explainInput.value.trim()
  if (!text) return
  await triggerExplainStream({ userInput: text }, text)
}

async function handleStartQuiz() {
  if (!currentSession.value) return
  actionLoading.value = true
  lastQuizResult.value = null
  try {
    currentSession.value = await startQuizApi(currentSession.value.id)
    await refreshSidebar()
    await scrollToBottom()
  } catch (err: unknown) {
    ElMessage.error(extractError(err, '进入小测验失败'))
  } finally {
    actionLoading.value = false
  }
}

async function handleSubmitQuiz(payload: QuizSubmitRequest) {
  if (!currentSession.value) return
  actionLoading.value = true
  try {
    const res = await submitQuizApi(currentSession.value.id, payload)
    lastQuizResult.value = res
    currentSession.value = res.session
    await refreshSidebar()
    await scrollToBottom()
  } catch (err: unknown) {
    ElMessage.error(extractError(err, '提交小测验判分失败'))
  } finally {
    actionLoading.value = false
  }
}

async function handleGenerateCard() {
  const session = currentSession.value
  const pointId = session?.point?.id
  if (!session || pointId == null) return
  await router.push({
    path: '/cards',
    query: {
      pointId: String(pointId),
      sessionId: String(session.id)
    }
  })
}

async function handleConfirmPark() {
  if (!currentSession.value) return
  actionLoading.value = true
  try {
    currentSession.value = await parkSessionApi(
      currentSession.value.id,
      parkBreakpoint.value.trim() || undefined
    )
    showParkDialog.value = false
    parkBreakpoint.value = ''
    ElMessage.success('已保存断点并搁置，随时可从左侧未完成列表继续')
    await refreshSidebar()
  } catch (err: unknown) {
    ElMessage.error(extractError(err, '搁置会话失败'))
  } finally {
    actionLoading.value = false
  }
}

async function handleConfirmBlock() {
  if (!currentSession.value) return
  if (!blockReason.value.trim() || !blockBy.value.trim()) {
    ElMessage.warning('请填写卡住原因与所缺前置概念')
    return
  }
  actionLoading.value = true
  try {
    currentSession.value = await blockSessionApi(
      currentSession.value.id,
      blockReason.value.trim(),
      blockBy.value.trim()
    )
    showBlockDialog.value = false
    blockReason.value = ''
    blockBy.value = ''
    ElMessage.warning('已标记为前置卡住，后续可先补齐前置再回来继续')
    await refreshSidebar()
  } catch (err: unknown) {
    ElMessage.error(extractError(err, '标记前置卡住失败'))
  } finally {
    actionLoading.value = false
  }
}

function extractError(err: unknown, fallback: string): string {
  if (typeof err === 'object' && err !== null) {
    const maybeAxios = err as { response?: { data?: { message?: string } }; message?: string }
    if (maybeAxios.response?.data?.message) return maybeAxios.response.data.message
    if (maybeAxios.message) return maybeAxios.message
  }
  return fallback
}

onMounted(async () => {
  await refreshSidebar()
  const qId = Number(route.query.sessionId)
  if (!Number.isNaN(qId) && qId > 0) {
    await selectSession(qId)
  }
})
</script>

<template>
  <div class="flex min-h-[540px] flex-1">
    <!-- Left Sidebar: New Session + Unfinished Points + Recent Sessions -->
    <aside
      id="workspace-sidebar-panel"
      class="workspace-sidebar flex min-w-0 shrink-0 flex-col overflow-hidden rounded-2xl border border-slate-200 bg-white"
      :class="{ 'is-collapsed': sidebarCollapsed }"
      :inert="sidebarCollapsed"
      :aria-hidden="sidebarCollapsed"
    >
      <div class="workspace-sidebar-drawer flex h-full flex-col">
      <div class="p-3.5 border-b border-slate-100 flex items-center gap-2">
        <el-button
          type="primary"
          class="flex-1"
          data-testid="new-session-btn"
          @click="startNewQuestionMode"
        >
          <el-icon class="mr-1"><Plus /></el-icon>
          发起新提问
        </el-button>
        <el-button :icon="Refresh" circle plain :loading="listLoading" @click="refreshSidebar" />
      </div>

      <div class="flex-1 overflow-y-auto p-3 space-y-5">
        <!-- Unfinished Points (in_progress / parked / blocked) -->
        <div>
          <div class="px-1.5 mb-2 text-xs font-semibold text-slate-500 flex items-center justify-between">
            <span>未完成 / 搁置 / 卡住</span>
            <span class="text-[11px] bg-slate-100 px-1.5 py-0.5 rounded-full">
              {{ unfinishedPoints.length }}
            </span>
          </div>

          <div v-if="unfinishedPoints.length === 0" class="px-2 py-3 text-xs text-slate-400">
            暂无未完成知识点
          </div>
          <div v-else class="space-y-1.5">
            <button
              v-for="pt in unfinishedPoints"
              :key="pt.id"
              type="button"
              class="w-full text-left p-2.5 rounded-xl border border-slate-100 hover:border-blue-200 hover:bg-blue-50/40 transition-colors"
              @click="handleResumePoint(pt.id)"
            >
              <div class="flex items-center justify-between gap-2">
                <span class="text-xs font-semibold text-slate-800 truncate">{{ pt.name }}</span>
                <el-tag size="small" :type="statusTagType(pt.status)" effect="plain">
                  {{ statusLabel(pt.status) }}
                </el-tag>
              </div>
              <div v-if="pt.breakpoint" class="text-[11px] text-amber-700 mt-1 line-clamp-2">
                断点：{{ pt.breakpoint }}
              </div>
              <div v-else-if="pt.blockedBy" class="text-[11px] text-rose-700 mt-1 line-clamp-2">
                缺前置：{{ pt.blockedBy }}
              </div>
            </button>
          </div>
        </div>

        <!-- Recent Study Sessions -->
        <div>
          <div class="px-1.5 mb-2 text-xs font-semibold text-slate-500">近期辅导会话</div>
          <div v-if="sessions.length === 0" class="px-2 py-3 text-xs text-slate-400">
            还没有历史会话，右侧输入问题开始吧
          </div>
          <div v-else class="space-y-1.5">
            <button
              v-for="s in sessions"
              :key="s.id"
              type="button"
              class="w-full text-left p-2.5 rounded-xl border transition-colors"
              :class="
                currentSession?.id === s.id
                  ? 'border-blue-300 bg-blue-50/70'
                  : 'border-slate-100 hover:bg-slate-50'
              "
              @click="selectSession(s.id)"
            >
              <div class="text-xs font-medium text-slate-800 line-clamp-2">
                <LearnerMarkdown inline :source="s.question" />
              </div>
              <div class="mt-1.5 flex items-center justify-between gap-1 text-[11px] text-slate-400">
                <span class="truncate">{{ s.pointName || s.phase }}</span>
                <el-tag size="small" :type="statusTagType(s.status)" effect="plain">
                  {{ statusLabel(s.status) }}
                </el-tag>
              </div>
            </button>
          </div>
        </div>
      </div>
      </div>
    </aside>

    <!-- Main Workspace Area -->
    <div class="relative flex min-h-0 min-w-0 flex-1">
      <button
        type="button"
        class="workspace-edge-toggle"
        data-testid="workspace-sidebar-toggle"
        :aria-expanded="!sidebarCollapsed"
        aria-controls="workspace-sidebar-panel"
        :title="sidebarCollapsed ? '展开侧栏' : '收起侧栏'"
        :aria-label="sidebarCollapsed ? '展开侧栏' : '收起侧栏'"
        @click="toggleWorkspaceSidebar"
      >
        <svg viewBox="0 0 8 10" width="8" height="10" aria-hidden="true">
          <path v-if="sidebarCollapsed" fill="currentColor" d="M1.2.8 6.8 5 1.2 9.2z" />
          <path v-else fill="currentColor" d="M6.8.8 1.2 5l5.6 4.2z" />
        </svg>
      </button>
      <section class="flex h-full min-h-0 min-w-0 flex-1 flex-col overflow-hidden rounded-2xl border border-slate-200 bg-white">
      <!-- Empty / New Question View -->
      <div v-if="!currentSession" class="flex-1 flex flex-col items-center justify-center p-8 max-w-2xl mx-auto w-full">
        <div class="text-center mb-6">
          <div class="inline-flex items-center px-3 py-1 rounded-full bg-blue-50 text-blue-700 text-xs font-semibold mb-3">
            苏格拉底式四阶段学习：闪回 → 诊断卡点 → 分步拆解 → 迁移检验
          </div>
          <h2 class="text-xl font-bold text-slate-900">今天想彻底弄懂哪个 CS 原理？</h2>
          <p class="text-sm text-slate-500 mt-1.5">
            我会先结合你的个人知识基线定位具体卡点，每次只推进一步，最后用微变式迁移题检验真懂。
          </p>
        </div>

        <div class="w-full space-y-3">
          <el-input
            v-model="newQuestion"
            type="textarea"
            :rows="3"
            placeholder="例如：为什么 Redis BGSAVE fork 子进程时不会瞬间把内存翻倍？"
            data-testid="new-question-input"
            @keydown.ctrl.enter="handleCreateSession()"
          />
          <div class="flex justify-end">
            <el-button
              type="primary"
              size="large"
              :loading="actionLoading"
              :disabled="!newQuestion.trim()"
              data-testid="start-session-btn"
              @click="handleCreateSession()"
            >
              开始辅导会话
            </el-button>
          </div>
        </div>

        <div class="w-full mt-8">
          <div class="text-xs font-semibold text-slate-400 mb-2.5">或者点击示例问题快速体验：</div>
          <div class="grid grid-cols-1 gap-2">
            <button
              v-for="example in EXAMPLE_QUESTIONS"
              :key="example"
              type="button"
              class="text-left px-4 py-2.5 rounded-xl border border-slate-200 text-sm text-slate-700 hover:border-blue-300 hover:bg-blue-50/40 transition-colors"
              @click="handleCreateSession(example)"
            >
              {{ example }}
            </button>
          </div>
        </div>
      </div>

      <!-- Active / Loaded Session View -->
      <template v-else>
        <!-- Top Stage Progress Bar & Point Status -->
        <div class="px-5 py-3.5 border-b border-slate-200 bg-slate-50/70 flex flex-wrap items-center justify-between gap-3">
          <div class="flex items-center gap-2 flex-wrap">
            <div
              v-for="(phase, idx) in PHASES"
              :key="phase.key"
              class="px-3 py-1 rounded-full text-xs font-medium transition-colors"
              :class="
                idx === activePhaseIndex
                  ? 'bg-blue-600 text-white shadow-sm'
                  : idx < activePhaseIndex
                    ? 'bg-emerald-100 text-emerald-700'
                    : 'bg-slate-200/70 text-slate-500'
              "
            >
              {{ phase.label }}
            </div>
          </div>

          <div class="flex items-center gap-2 text-xs">
            <span v-if="currentSession.point" class="font-semibold text-slate-700">
              {{ currentSession.point.name }}
            </span>
            <el-tag
              v-if="currentSession.point"
              size="small"
              :type="statusTagType(currentSession.point.status)"
            >
              {{ statusLabel(currentSession.point.status) }} · 第 {{ currentSession.point.box }} 盒
            </el-tag>
            <el-tag size="small" :type="statusTagType(currentSession.status)" effect="plain">
              会话：{{ statusLabel(currentSession.status) }}
            </el-tag>
          </div>
        </div>

        <!-- Scrollable Body: Messages + Stage Interactive Card -->
        <div ref="messagesContainer" class="flex-1 overflow-y-auto p-5 space-y-4">
          <!-- Breakpoint Banner if resumed -->
          <div
            v-if="currentSession.breakpoint"
            class="bg-amber-50 border border-amber-200 rounded-xl px-4 py-2.5 text-xs text-amber-800"
          >
            <span class="font-semibold">当前断点：</span>{{ currentSession.breakpoint }}
          </div>

          <!-- Conversation History -->
          <div
            v-for="msg in currentSession.messages"
            :key="msg.id"
            class="flex"
            :class="msg.role === 'user' ? 'justify-end' : 'justify-start'"
          >
            <div
              class="max-w-[82%] min-w-0 rounded-2xl px-4 py-3 text-sm leading-relaxed"
              :class="
                msg.role === 'user'
                  ? 'bg-blue-600 text-white rounded-br-sm'
                  : 'bg-slate-100 text-slate-800 rounded-bl-sm'
              "
            >
              <LearnerMarkdown :source="msg.content" :inverse="msg.role === 'user'" />
            </div>
          </div>

          <!-- Optimistic Pending User Message + Live SSE Streaming Assistant Bubble -->
          <div v-if="streaming && pendingUserMessage" class="flex justify-end">
            <div class="max-w-[82%] min-w-0 rounded-2xl rounded-br-sm px-4 py-3 text-sm bg-blue-600 text-white leading-relaxed">
              <LearnerMarkdown :source="pendingUserMessage" inverse />
            </div>
          </div>
          <div v-if="streaming" class="flex justify-start">
            <div class="max-w-[82%] min-w-0 rounded-2xl rounded-bl-sm px-4 py-3 text-sm bg-slate-100 text-slate-800 leading-relaxed">
              <LearnerMarkdown v-if="streamingText" :source="streamingText" />
              <template v-else>正在结合你的知识基线思考下一步拆解...</template>
              <span class="inline-block w-1.5 h-4 ml-1 bg-blue-500 animate-pulse align-middle" />
            </div>
          </div>

          <!-- Stage 1: Flashback -->
          <FlashbackPanel
            v-if="
              currentSession.status === 'active' &&
              currentSession.phase === 'flashback' &&
              currentSession.flashbackCandidate
            "
            :candidate="currentSession.flashbackCandidate"
            :loading="actionLoading"
            @decide="handleFlashbackDecision"
          />

          <!-- Stage 2: Diagnose -->
          <DiagnosePanel
            v-if="currentSession.status === 'active' && currentSession.phase === 'diagnose'"
            :session="currentSession"
            :loading="actionLoading"
            :duplicate-candidates="duplicateCandidates"
            :show-duplicate-dialog="showDuplicateDialog"
            @confirm="handleCheckpointConfirm"
            @close-duplicate="showDuplicateDialog = false"
          />

          <!-- Stage 4: Quiz -->
          <QuizPanel
            v-if="currentSession.phase === 'quiz'"
            :session="currentSession"
            :loading="actionLoading"
            :last-result="lastQuizResult"
            @submit="handleSubmitQuiz"
            @go-onboarding="router.push('/onboarding')"
            @new-session="startNewQuestionMode"
            @generate-card="handleGenerateCard"
            @go-review="router.push('/review')"
          />

          <!-- Parked / Blocked Banner -->
          <div
            v-if="currentSession.status === 'parked' || currentSession.status === 'blocked'"
            class="bg-slate-50 border border-slate-200 rounded-2xl p-4 flex items-center justify-between gap-4"
          >
            <div class="text-sm text-slate-700">
              <span class="font-semibold">
                {{ currentSession.status === 'parked' ? '本会话已搁置保存断点。' : '本会话已标记前置卡住。' }}
              </span>
              <span v-if="currentSession.point?.blockedBy" class="ml-1 text-rose-700">
                缺少前置：{{ currentSession.point.blockedBy }}
              </span>
            </div>
            <el-button
              v-if="currentSession.point"
              type="primary"
              size="small"
              :icon="VideoPlay"
              @click="handleResumePoint(currentSession.point.id)"
            >
              重新继续学习
            </el-button>
          </div>
        </div>

        <!-- Stage 3 Bottom Control Bar (Explain Phase Only) -->
        <div
          v-if="currentSession.status === 'active' && currentSession.phase === 'explain'"
          class="p-4 border-t border-slate-200 bg-slate-50/70 space-y-3"
        >
          <div class="flex flex-wrap items-center gap-2">
            <el-button
              size="small"
              type="primary"
              plain
              :disabled="streaming || actionLoading"
              data-testid="explain-continue-btn"
              @click="triggerExplainStream({ action: 'continue' })"
            >
              继续（下一步）
            </el-button>
            <el-button
              size="small"
              plain
              :disabled="streaming || actionLoading"
              @click="triggerExplainStream({ action: 'confused' })"
            >
              没懂
            </el-button>
            <el-button
              size="small"
              plain
              :disabled="streaming || actionLoading"
              @click="triggerExplainStream({ action: 'rephrase' })"
            >
              换个说法
            </el-button>
            <el-button
              size="small"
              type="warning"
              plain
              :disabled="streaming || actionLoading"
              @click="showParkDialog = true"
            >
              先到这（搁置）
            </el-button>
            <el-button
              size="small"
              type="danger"
              plain
              :disabled="streaming || actionLoading"
              @click="showBlockDialog = true"
            >
              前置知识太深先卡住
            </el-button>
            <el-button
              size="small"
              type="success"
              class="!ml-auto"
              :disabled="streaming || actionLoading"
              data-testid="enter-quiz-btn"
              @click="handleStartQuiz"
            >
              进入迁移小测验
            </el-button>
          </div>

          <div class="flex gap-2">
            <el-input
              v-model="explainInput"
              placeholder="回答刚才的微互动问题，或直接追问细节..."
              :disabled="streaming"
              @keyup.enter="handleSendExplainInput"
            />
            <el-button
              type="primary"
              :loading="streaming"
              :disabled="!explainInput.trim()"
              @click="handleSendExplainInput"
            >
              发送
            </el-button>
          </div>
        </div>
      </template>
      </section>
    </div>

    <!-- Park Dialog -->
    <el-dialog v-model="showParkDialog" title="先到这 · 保存学习断点" width="460px">
      <p class="text-xs text-slate-500 mb-2">
        记录你当前学到的位置，下次点回来能直接从断点无缝继续：
      </p>
      <el-input
        v-model="parkBreakpoint"
        type="textarea"
        :rows="3"
        placeholder="例如：刚弄懂快照读和当前读的区别，下次继续看间隙锁如何锁定开区间"
      />
      <template #footer>
        <el-button @click="showParkDialog = false">取消</el-button>
        <el-button type="warning" :loading="actionLoading" @click="handleConfirmPark">
          保存断点并搁置
        </el-button>
      </template>
    </el-dialog>

    <!-- Block Dialog -->
    <el-dialog v-model="showBlockDialog" title="前置知识断层 · 标记卡住" width="460px">
      <div class="space-y-3">
        <div>
          <div class="text-xs font-semibold text-slate-600 mb-1">缺少的前置概念名称</div>
          <el-input v-model="blockBy" placeholder="例如：TLB 地址转换缓冲 / 虚拟内存分页" />
        </div>
        <div>
          <div class="text-xs font-semibold text-slate-600 mb-1">卡住原因说明</div>
          <el-input
            v-model="blockReason"
            type="textarea"
            :rows="3"
            placeholder="例如：还没建立虚拟页号到物理页框映射的直觉，直接讲多级页表太跳跃"
          />
        </div>
      </div>
      <template #footer>
        <el-button @click="showBlockDialog = false">取消</el-button>
        <el-button type="danger" :loading="actionLoading" @click="handleConfirmBlock">
          确认标记为卡住
        </el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.workspace-sidebar {
  width: 18rem;
  margin-right: 1.25rem;
  transition:
    width 240ms ease-out,
    margin-right 240ms ease-out;
}

.workspace-sidebar.is-collapsed {
  width: 0;
  margin-right: 0;
  border-width: 0;
  pointer-events: none;
}

.workspace-sidebar-drawer {
  width: 18rem;
  min-width: 18rem;
  flex-shrink: 0;
  transform: translateX(0);
  transition: transform 240ms ease-out;
}

.workspace-sidebar.is-collapsed .workspace-sidebar-drawer {
  transform: translateX(-18rem);
}

.workspace-edge-toggle {
  position: absolute;
  top: 50%;
  left: 0;
  z-index: 20;
  display: flex;
  width: 18px;
  height: 40px;
  align-items: center;
  justify-content: center;
  transform: translate(-50%, -50%);
  border-radius: 999px;
  border: 1px solid #e2e8f0;
  background: #fff;
  color: #475569;
  box-shadow: 0 1px 2px rgb(15 23 42 / 0.08);
  cursor: pointer;
  padding: 0;
}

.workspace-edge-toggle:hover {
  border-color: #2563eb;
  color: #2563eb;
}

.workspace-edge-toggle:focus-visible {
  outline: 2px solid #2563eb;
  outline-offset: 2px;
}

@media (prefers-reduced-motion: reduce) {
  .workspace-sidebar,
  .workspace-sidebar-drawer {
    transition-duration: 0ms;
  }
}
</style>
