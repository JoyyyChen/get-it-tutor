<script setup lang="ts">
import { ref } from 'vue'
import { Collection } from '@element-plus/icons-vue'
import type { QuizSubmitRequest, QuizSubmitResponse, SessionDetail } from '@/types/session'
import LearnerMarkdown from '@/components/markdown/LearnerMarkdown.vue'

defineProps<{
  session: SessionDetail
  loading: boolean
  lastResult: QuizSubmitResponse | null
}>()

const emit = defineEmits<{
  (e: 'submit', payload: QuizSubmitRequest): void
  (e: 'go-onboarding'): void
  (e: 'new-session'): void
  (e: 'generate-card'): void
  (e: 'go-review'): void
}>()

const answer = ref('')
const mode = ref<'transfer' | 'retell'>('transfer')

function handleSubmit() {
  if (!answer.value.trim()) return
  emit('submit', {
    answer: answer.value,
    mode: mode.value
  })
}
</script>

<template>
  <div class="bg-white border border-slate-200 rounded-2xl p-5 space-y-4 shadow-sm">
    <div class="flex items-center justify-between gap-3">
      <div>
        <div class="text-xs font-semibold text-emerald-600 mb-1">阶段 4 · 迁移小测验</div>
        <h3 class="text-base font-semibold text-slate-900">用你自己的话讲清因果链</h3>
      </div>
      <el-radio-group v-if="session.status === 'active'" v-model="mode" size="small">
        <el-radio-button value="transfer">迁移场景作答</el-radio-button>
        <el-radio-button value="retell">复述保底</el-radio-button>
      </el-radio-group>
    </div>

    <div
      v-if="session.quizPrompt"
      class="bg-emerald-50/70 border border-emerald-200 rounded-xl p-4 text-sm text-slate-800 leading-relaxed"
    >
      <LearnerMarkdown :source="session.quizPrompt" />
    </div>

    <div v-if="session.status === 'active'" class="space-y-3">
      <el-input
        v-model="answer"
        type="textarea"
        :rows="4"
        placeholder="请用你自己的原话写出触发条件、核心因果与边界（你的原话会原样保存供后续复习对照）..."
        data-testid="quiz-answer-input"
      />
      <div class="flex items-center justify-between gap-3">
        <span class="text-xs text-slate-500">
          提示：当场答对上限记为「新学会」，隔天及以后不靠提示独立答对才升级「已掌握」。
        </span>
        <el-button
          type="primary"
          :loading="loading"
          :disabled="!answer.trim()"
          data-testid="quiz-submit-btn"
          @click="handleSubmit"
        >
          提交判分
        </el-button>
      </div>
    </div>

    <!-- Structured Grading Feedback -->
    <div
      v-if="lastResult || session.lastFeedback"
      class="rounded-xl p-4 border space-y-3"
      :class="
        (lastResult?.passed ?? session.lastQuizPassed)
          ? 'bg-emerald-50/60 border-emerald-200'
          : 'bg-amber-50/60 border-amber-200'
      "
    >
      <div class="flex items-center justify-between gap-2">
        <div class="text-sm font-semibold text-slate-900">
          {{
            (lastResult?.passed ?? session.lastQuizPassed)
              ? '通过检验！知识点状态已更新'
              : '还差一点，先看看逐点反馈再补充'
          }}
        </div>
        <el-tag
          v-if="session.point?.status"
          size="small"
          :type="session.point.status === 'mastered' ? 'success' : 'primary'"
        >
          {{ session.point.status === 'mastered' ? '已掌握 (mastered)' : '新学会 (learned)' }}
        </el-tag>
      </div>

      <LearnerMarkdown
        v-if="lastResult?.feedback || session.lastFeedback"
        class="text-sm text-slate-700"
        :source="lastResult?.feedback || session.lastFeedback || ''"
      />

      <div class="grid grid-cols-1 md:grid-cols-2 gap-3 text-xs">
        <div
          v-if="(lastResult?.matchedPoints || session.lastMatchedPoints)?.length"
          class="bg-white rounded-lg p-3 border border-emerald-100"
        >
          <div class="font-semibold text-emerald-700 mb-1">答对要点</div>
          <ul class="list-disc pl-4 space-y-1 text-slate-700">
            <li
              v-for="(pt, idx) in (lastResult?.matchedPoints || session.lastMatchedPoints)"
              :key="idx"
            >
              <LearnerMarkdown v-if="pt" :source="pt" />
            </li>
          </ul>
        </div>
        <div
          v-if="(lastResult?.missingPoints || session.lastMissingPoints)?.length"
          class="bg-white rounded-lg p-3 border border-amber-100"
        >
          <div class="font-semibold text-amber-700 mb-1">遗漏 / 待补充要点</div>
          <ul class="list-disc pl-4 space-y-1 text-slate-700">
            <li
              v-for="(pt, idx) in (lastResult?.missingPoints || session.lastMissingPoints)"
              :key="idx"
            >
              <LearnerMarkdown v-if="pt" :source="pt" />
            </li>
          </ul>
        </div>
      </div>

      <div v-if="session.point?.userWords" class="bg-white rounded-lg p-3 border border-slate-200 text-xs">
        <div class="font-semibold text-slate-500 mb-1">已原样保存你的原话：</div>
        <LearnerMarkdown class="text-slate-800" :source="session.point.userWords" />
        <div v-if="session.point.aiNote" class="mt-2 pt-2 border-t border-slate-100 text-slate-600">
          <div class="font-semibold text-blue-700">AI 细微纠偏：</div>
          <LearnerMarkdown :source="session.point.aiNote" />
        </div>
      </div>

      <div
        v-if="session.status === 'completed' && !session.profileInitialized"
        class="bg-blue-50 border border-blue-200 rounded-lg p-3 flex items-center justify-between gap-3 text-xs text-blue-800"
      >
        <span>你还没有完成 6 领域知识基线定级，去设定一下能让下次讲解更精准贴合你的水平。</span>
        <el-button size="small" type="primary" plain @click="emit('go-onboarding')">
          前往定级
        </el-button>
      </div>

      <div v-if="session.status === 'completed'" class="flex flex-wrap items-center gap-2 pt-1">
        <el-button
          v-if="
            session.point &&
            (session.point.status === 'learned' || session.point.status === 'mastered')
          "
          type="success"
          data-testid="generate-card-btn"
          @click="emit('generate-card')"
        >
          <el-icon class="mr-1"><Collection /></el-icon>
          生成知识卡片
        </el-button>
        <el-button type="primary" plain @click="emit('new-session')">
          发起下一个 CS 问题
        </el-button>
        <el-button plain data-testid="go-review-btn" @click="emit('go-review')">
          前往间隔复习
        </el-button>
      </div>
    </div>
  </div>
</template>
