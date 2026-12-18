<script setup lang="ts">
import { ref, watch } from 'vue'
import type { CheckpointConfirmRequest, DuplicateCandidate, SessionDetail } from '@/types/session'
import LearnerMarkdown from '@/components/markdown/LearnerMarkdown.vue'

const DOMAIN_OPTIONS = [
  { key: 'code', label: '编程与代码' },
  { key: 'dsa', label: '数据结构与算法' },
  { key: 'systems', label: '操作系统与底层' },
  { key: 'network', label: '计算机网络' },
  { key: 'database', label: '数据库与存储' },
  { key: 'tooling', label: '工程工具与部署' }
]

const props = defineProps<{
  session: SessionDetail
  loading: boolean
  duplicateCandidates: DuplicateCandidate[]
  showDuplicateDialog: boolean
}>()

const emit = defineEmits<{
  (e: 'confirm', payload: CheckpointConfirmRequest): void
  (e: 'close-duplicate'): void
}>()

const selectedOptions = ref<string[]>([])
const customStickingPoint = ref('')
const pointName = ref(props.session.suggestedPointName || '')
const selectedDomains = ref<string[]>(
  props.session.suggestedDomains?.length ? [...props.session.suggestedDomains] : ['systems']
)

watch(
  () => props.session.id,
  () => {
    selectedOptions.value = []
    customStickingPoint.value = ''
    pointName.value = props.session.suggestedPointName || ''
    selectedDomains.value = props.session.suggestedDomains?.length
      ? [...props.session.suggestedDomains]
      : ['systems']
  }
)

watch(
  () => props.session.suggestedPointName,
  (val) => {
    if (val && !pointName.value) {
      pointName.value = val
    }
  }
)

function buildBasePayload(): CheckpointConfirmRequest {
  return {
    selectedOptions: selectedOptions.value,
    customStickingPoint: customStickingPoint.value.trim() || undefined,
    pointName: pointName.value.trim() || undefined,
    domains: selectedDomains.value.length ? selectedDomains.value : ['systems']
  }
}

function handleSubmit() {
  emit('confirm', buildBasePayload())
}

function handleBindExisting(pointId: number) {
  emit('confirm', {
    ...buildBasePayload(),
    pointId
  })
}

function handleForceNew() {
  emit('confirm', {
    ...buildBasePayload(),
    forceNew: true
  })
}
</script>

<template>
  <div class="bg-white border border-slate-200 rounded-2xl p-5 space-y-4 shadow-sm">
    <div>
      <div class="text-xs font-semibold text-blue-600 mb-1">阶段 2 · 选择卡点</div>
      <h3 class="text-base font-semibold text-slate-900">先看全貌，再选出你最卡的那一环</h3>
      <div v-if="session.overview" class="mt-2 text-sm text-slate-700 leading-relaxed bg-slate-50 p-3.5 rounded-xl">
        <LearnerMarkdown :source="session.overview" />
      </div>
    </div>

    <div
      v-if="session.relatedHints?.length"
      class="bg-indigo-50 border border-indigo-100 rounded-xl p-3 text-xs text-indigo-800 space-y-1"
    >
      <div class="font-semibold">已学知识关联提示</div>
      <div v-for="(hint, idx) in session.relatedHints" :key="idx" class="flex gap-1">
        <span>•</span>
        <LearnerMarkdown v-if="hint" class="min-w-0 flex-1" :source="hint" />
      </div>
    </div>

    <div class="space-y-2">
      <div class="text-xs font-semibold text-slate-600">勾选你最困惑的卡点（可多选）：</div>
      <el-checkbox-group v-model="selectedOptions" class="flex flex-col gap-2">
        <el-checkbox
          v-for="opt in session.stickingOptions"
          :key="opt"
          :value="opt"
          class="!mr-0 !h-auto py-2 px-3 rounded-xl border border-slate-200 hover:border-blue-300"
        >
          <span class="text-sm text-slate-800 whitespace-normal">
            <LearnerMarkdown inline :source="opt" />
          </span>
        </el-checkbox>
      </el-checkbox-group>
    </div>

    <div class="space-y-2">
      <div class="text-xs font-semibold text-slate-600">或者补充你自己的卡点描述（可选）：</div>
      <el-input
        v-model="customStickingPoint"
        type="textarea"
        :rows="2"
        placeholder="例如：我没想明白父子进程共享物理页时，写入为什么会触发内核介入..."
      />
    </div>

    <div class="grid grid-cols-1 md:grid-cols-2 gap-3 pt-1">
      <div>
        <div class="text-xs font-semibold text-slate-600 mb-1">归档知识点名称</div>
        <el-input v-model="pointName" placeholder="规范知识点名称" />
      </div>
      <div>
        <div class="text-xs font-semibold text-slate-600 mb-1">所属领域（跨领域按最低档位讲解）</div>
        <el-select v-model="selectedDomains" multiple class="w-full" placeholder="选择领域">
          <el-option
            v-for="d in DOMAIN_OPTIONS"
            :key="d.key"
            :label="d.label"
            :value="d.key"
          />
        </el-select>
      </div>
    </div>

    <div class="pt-1">
      <el-button
        type="primary"
        :loading="loading"
        :disabled="selectedOptions.length === 0 && !customStickingPoint.trim()"
        data-testid="confirm-checkpoint-btn"
        @click="handleSubmit"
      >
        确认卡点，进入分步拆解
      </el-button>
    </div>

    <!-- Duplicate Knowledge Point Confirmation Modal -->
    <el-dialog
      :model-value="showDuplicateDialog"
      title="检测到相似的已有知识点"
      width="520px"
      @close="emit('close-duplicate')"
    >
      <p class="text-sm text-slate-600 mb-3">
        为了避免知识点重复建档，请选择直接绑定并更新已有知识点，或确认新建一条独立记录：
      </p>
      <div class="space-y-2.5">
        <div
          v-for="cand in duplicateCandidates"
          :key="cand.pointId"
          class="border border-slate-200 rounded-xl p-3 flex items-center justify-between gap-3"
        >
          <div class="min-w-0">
            <div class="text-sm font-semibold text-slate-900 truncate">{{ cand.name }}</div>
            <div class="text-xs text-slate-500 mt-0.5">
              状态：{{ cand.status }} · 卡点：{{ cand.stickingPoint || '无' }}
            </div>
          </div>
          <el-button
            size="small"
            type="primary"
            plain
            :loading="loading"
            @click="handleBindExisting(cand.pointId)"
          >
            绑定此知识点
          </el-button>
        </div>
      </div>
      <template #footer>
        <div class="flex justify-between items-center">
          <el-button @click="emit('close-duplicate')">取消</el-button>
          <el-button type="warning" plain :loading="loading" @click="handleForceNew">
            仍作为新知识点创建
          </el-button>
        </div>
      </template>
    </el-dialog>
  </div>
</template>
