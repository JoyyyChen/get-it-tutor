<script setup lang="ts">
import type { FlashbackCandidate } from '@/types/session'
import LearnerMarkdown from '@/components/markdown/LearnerMarkdown.vue'

defineProps<{
  candidate: FlashbackCandidate
  loading: boolean
}>()

const emit = defineEmits<{
  (e: 'decide', decision: 'remembered' | 'forgot'): void
}>()
</script>

<template>
  <div class="bg-amber-50/70 border border-amber-200 rounded-2xl p-5 space-y-4">
    <div class="flex items-start justify-between gap-4">
      <div>
        <div class="inline-flex items-center gap-2 text-xs font-semibold text-amber-700 mb-1">
          <span>阶段 1 · 记忆闪回</span>
          <span class="px-2 py-0.5 rounded-full bg-amber-100">第 {{ candidate.box }} 盒</span>
          <span v-if="candidate.learnedAt" class="text-amber-600/80">
            上次学习：{{ candidate.learnedAt }}
          </span>
        </div>
        <h3 class="text-base font-semibold text-slate-900">
          你之前学过高度相似的知识点：{{ candidate.pointName }}
        </h3>
      </div>
    </div>

    <div class="grid grid-cols-1 md:grid-cols-2 gap-3 text-sm">
      <div class="bg-white rounded-xl p-3.5 border border-amber-100">
        <div class="text-xs font-semibold text-slate-500 mb-1">当时的核心卡点</div>
        <div class="text-slate-800">
          <LearnerMarkdown v-if="candidate.stickingPoint" :source="candidate.stickingPoint" />
          <template v-else>暂无记录</template>
        </div>
      </div>

      <div class="bg-white rounded-xl p-3.5 border border-amber-100">
        <div class="text-xs font-semibold text-slate-500 mb-1">关键材料 / 记忆锚点</div>
        <ul v-if="candidate.keyMaterial?.length" class="list-disc pl-4 space-y-1 text-slate-800">
          <li v-for="(item, idx) in candidate.keyMaterial" :key="idx">
            <LearnerMarkdown v-if="item" :source="item" />
            <template v-else>暂无记录</template>
          </li>
        </ul>
        <div v-else class="text-slate-400">暂无记录</div>
      </div>

      <div class="bg-white rounded-xl p-3.5 border border-amber-100">
        <div class="text-xs font-semibold text-slate-500 mb-1">你当时的原话复述</div>
        <div class="text-slate-800">
          <LearnerMarkdown v-if="candidate.userWords" :source="candidate.userWords" />
          <template v-else>暂无记录</template>
        </div>
      </div>

      <div class="bg-white rounded-xl p-3.5 border border-amber-100">
        <div class="text-xs font-semibold text-slate-500 mb-1">AI 补充纠偏</div>
        <div class="text-slate-800">
          <LearnerMarkdown v-if="candidate.aiNote" :source="candidate.aiNote" />
          <template v-else>暂无记录</template>
        </div>
      </div>
    </div>

    <div class="flex flex-wrap items-center gap-3 pt-1">
      <el-button
        type="primary"
        :loading="loading"
        data-testid="flashback-remembered-btn"
        @click="emit('decide', 'remembered')"
      >
        想起来了，直接结合本题讲透
      </el-button>
      <el-button
        type="warning"
        plain
        :loading="loading"
        data-testid="flashback-forgot-btn"
        @click="emit('decide', 'forgot')"
      >
        忘了，重新定位卡点学
      </el-button>
    </div>
  </div>
</template>
