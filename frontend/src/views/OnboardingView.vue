<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import {
  Check,
  Delete,
  Plus,
  RefreshRight,
  WarningFilled
} from '@element-plus/icons-vue'
import {
  fetchProfileBaselineApi,
  fetchProfileMetadataApi,
  previewVocabApi,
  saveProfileBaselineApi,
  updateProfileRulesApi,
  updateProfileTierApi
} from '@/api/profile'
import { useAuthStore } from '@/stores/auth'
import type {
  BannedWordRule,
  DomainKey,
  ProfileBaseline,
  ProfileMetadata,
  ScaffoldCode,
  TierLevel
} from '@/types/profile'

const authStore = useAuthStore()

const TIER_LEVELS: TierLevel[] = ['L0', 'L1', 'L2', 'L3']

const loading = ref(true)
const saving = ref(false)
const savingRules = ref(false)
const loadingPreview = ref(false)
const updatingDomain = ref<DomainKey | null>(null)

const metadata = ref<ProfileMetadata | null>(null)
const baseline = ref<ProfileBaseline | null>(null)
const mode = ref<'wizard' | 'manage'>('wizard')
const activeStep = ref(0)

const vocabPreview = ref<Record<DomainKey, string[]>>({
  code: [],
  dsa: [],
  systems: [],
  network: [],
  database: [],
  tooling: []
})

// Wizard form state
const form = reactive<{
  tiers: Record<DomainKey, TierLevel>
  languages: string[]
  scaffolds: ScaffoldCode[]
  uncheckedVocab: Record<DomainKey, string[]>
  bannedWords: BannedWordRule[]
  boundaries: string[]
}>({
  tiers: {
    code: 'L1',
    dsa: 'L1',
    systems: 'L1',
    network: 'L1',
    database: 'L1',
    tooling: 'L1'
  },
  languages: [],
  scaffolds: ['analogy', 'diagram'],
  uncheckedVocab: {
    code: [],
    dsa: [],
    systems: [],
    network: [],
    database: [],
    tooling: []
  },
  bannedWords: [],
  boundaries: []
})

// Manage mode editable rules state
const manageRules = reactive<{
  bannedWords: BannedWordRule[]
  boundaries: string[]
}>({
  bannedWords: [],
  boundaries: []
})

const customLanguageInput = ref('')
const wizardBoundaryInput = ref('')
const manageBoundaryInput = ref('')

const domainMap = computed(() => {
  const map: Partial<Record<DomainKey, { name: string; topics: string; tiers: Record<TierLevel, string> }>> = {}
  if (metadata.value) {
    for (const d of metadata.value.domains) {
      map[d.key] = { name: d.name, topics: d.topics, tiers: d.tiers }
    }
  }
  return map
})

const scaffoldLabelMap = computed(() => {
  const map: Record<string, string> = {}
  if (metadata.value) {
    for (const s of metadata.value.scaffoldOptions) {
      map[s.code] = s.label
    }
  }
  return map
})

const totalUncheckedCount = computed(() => {
  return Object.values(form.uncheckedVocab).reduce((sum, list) => sum + list.length, 0)
})

const manageUncheckedEntries = computed(() => {
  if (!baseline.value || !metadata.value) return []
  return metadata.value.domains
    .map((d) => ({
      domain: d.key,
      name: d.name,
      terms: baseline.value?.uncheckedVocab[d.key] ?? []
    }))
    .filter((item) => item.terms.length > 0)
})

function syncFormFromBaseline(data: ProfileBaseline) {
  form.tiers = { ...data.tiers }
  form.languages = [...data.languages]
  form.scaffolds = data.scaffolds.length > 0 ? [...data.scaffolds] : ['analogy', 'diagram']
  form.uncheckedVocab = {
    code: [...(data.uncheckedVocab.code ?? [])],
    dsa: [...(data.uncheckedVocab.dsa ?? [])],
    systems: [...(data.uncheckedVocab.systems ?? [])],
    network: [...(data.uncheckedVocab.network ?? [])],
    database: [...(data.uncheckedVocab.database ?? [])],
    tooling: [...(data.uncheckedVocab.tooling ?? [])]
  }
  form.bannedWords = data.bannedWords.map((r) => ({ ...r }))
  form.boundaries = [...data.boundaries]

  manageRules.bannedWords = data.bannedWords.map((r) => ({ ...r }))
  manageRules.boundaries = [...data.boundaries]
}

async function loadData() {
  loading.value = true
  try {
    const [meta, base] = await Promise.all([
      fetchProfileMetadataApi(),
      fetchProfileBaselineApi()
    ])
    metadata.value = meta
    baseline.value = base
    syncFormFromBaseline(base)
    mode.value = base.initialized ? 'manage' : 'wizard'
    activeStep.value = 0
  } catch (err: unknown) {
    const msg =
      (err as { response?: { data?: { message?: string } } })?.response?.data?.message ||
      '加载定级档案失败，请稍后重试'
    ElMessage.error(msg)
  } finally {
    loading.value = false
  }
}

onMounted(() => {
  loadData()
})

function toggleLanguage(lang: string) {
  const idx = form.languages.indexOf(lang)
  if (idx >= 0) {
    form.languages.splice(idx, 1)
  } else {
    form.languages.push(lang)
  }
}

function addCustomLanguage() {
  const val = customLanguageInput.value.trim()
  if (!val) return
  if (!form.languages.includes(val)) {
    form.languages.push(val)
  }
  customLanguageInput.value = ''
}

function toggleScaffold(code: ScaffoldCode) {
  const idx = form.scaffolds.indexOf(code)
  if (idx >= 0) {
    if (form.scaffolds.length === 1) {
      ElMessage.warning('请至少保留 1 种讲解方式')
      return
    }
    form.scaffolds.splice(idx, 1)
  } else {
    form.scaffolds.push(code)
  }
}

async function loadVocabPreview() {
  loadingPreview.value = true
  try {
    const res = await previewVocabApi({ tiers: { ...form.tiers } })
    vocabPreview.value = res.domains
    // Keep only unchecked terms that exist in the current preview for each domain
    for (const key of Object.keys(form.uncheckedVocab) as DomainKey[]) {
      const allowed = new Set(res.domains[key] ?? [])
      form.uncheckedVocab[key] = form.uncheckedVocab[key].filter((t) => allowed.has(t))
    }
  } catch (err: unknown) {
    const msg =
      (err as { response?: { data?: { message?: string } } })?.response?.data?.message ||
      '获取默认词表失败'
    ElMessage.error(msg)
  } finally {
    loadingPreview.value = false
  }
}

function isTermUnchecked(domain: DomainKey, term: string): boolean {
  return form.uncheckedVocab[domain]?.includes(term) ?? false
}

function toggleUncheckedTerm(domain: DomainKey, term: string) {
  const list = form.uncheckedVocab[domain]
  const idx = list.indexOf(term)
  if (idx >= 0) {
    list.splice(idx, 1)
  } else {
    list.push(term)
  }
}

async function goNextStep() {
  if (activeStep.value === 1) {
    if (form.scaffolds.length === 0) {
      ElMessage.warning('请至少选择 1 种讲解方式')
      return
    }
    activeStep.value = 2
    await loadVocabPreview()
    return
  }
  if (activeStep.value < 3) {
    activeStep.value += 1
  }
}

function goPrevStep() {
  if (activeStep.value > 0) {
    activeStep.value -= 1
  }
}

function addWizardBoundary() {
  const val = wizardBoundaryInput.value.trim()
  if (!val) return
  if (!form.boundaries.includes(val)) {
    form.boundaries.push(val)
  }
  wizardBoundaryInput.value = ''
}

function removeWizardBoundary(index: number) {
  form.boundaries.splice(index, 1)
}

function addWizardBannedWord() {
  form.bannedWords.push({ bad: '', good: '', except: '' })
}

function removeWizardBannedWord(index: number) {
  form.bannedWords.splice(index, 1)
}

function resetDefaultBannedWords(target: BannedWordRule[]) {
  if (!metadata.value) return
  target.splice(0, target.length, ...metadata.value.defaultBannedWords.map((r) => ({ ...r })))
  ElMessage.success('已恢复系统默认禁用词规则')
}

function validateBannedWords(rules: BannedWordRule[]): boolean {
  for (const r of rules) {
    if (!r.bad.trim() || !r.good.trim()) {
      ElMessage.warning('每条禁用词规则的「禁用词」与「替换词」均不能为空')
      return false
    }
  }
  return true
}

async function handleSaveBaseline() {
  if (form.scaffolds.length === 0) {
    ElMessage.warning('请至少选择 1 种讲解方式')
    return
  }
  if (!validateBannedWords(form.bannedWords)) {
    return
  }

  saving.value = true
  try {
    const uncheckedPayload: Partial<Record<DomainKey, string[]>> = {}
    for (const key of Object.keys(form.uncheckedVocab) as DomainKey[]) {
      if (form.tiers[key] !== 'L0' && form.uncheckedVocab[key].length > 0) {
        uncheckedPayload[key] = [...form.uncheckedVocab[key]]
      }
    }

    const saved = await saveProfileBaselineApi({
      tiers: { ...form.tiers },
      languages: [...form.languages],
      scaffolds: [...form.scaffolds],
      uncheckedVocab: uncheckedPayload,
      bannedWords: form.bannedWords.map((r) => ({
        bad: r.bad.trim(),
        good: r.good.trim(),
        except: (r.except ?? '').trim()
      })),
      boundaries: [...form.boundaries]
    })

    baseline.value = saved
    syncFormFromBaseline(saved)
    authStore.setProfileInitialized(true)
    mode.value = 'manage'
    ElMessage.success('知识基线已保存，可以开始个性化辅导啦！')
  } catch (err: unknown) {
    const msg =
      (err as { response?: { data?: { message?: string } } })?.response?.data?.message ||
      '保存定级档案失败'
    ElMessage.error(msg)
  } finally {
    saving.value = false
  }
}

function startReOnboarding() {
  if (baseline.value) {
    syncFormFromBaseline(baseline.value)
  }
  activeStep.value = 0
  mode.value = 'wizard'
}

function cancelReOnboarding() {
  if (baseline.value) {
    syncFormFromBaseline(baseline.value)
  }
  mode.value = 'manage'
}

async function handleSingleTierChange(domain: DomainKey, tier: TierLevel) {
  updatingDomain.value = domain
  try {
    const updated = await updateProfileTierApi({ domain, tier })
    baseline.value = updated
    syncFormFromBaseline(updated)
    const domainName = domainMap.value[domain]?.name ?? domain
    ElMessage.success(
      `已更新「${domainName}」档位为 ${tier}（如需核对新档位默认词表，可点击右上角重新走定级向导）`
    )
  } catch (err: unknown) {
    const msg =
      (err as { response?: { data?: { message?: string } } })?.response?.data?.message ||
      '更新档位失败'
    ElMessage.error(msg)
    if (baseline.value) {
      syncFormFromBaseline(baseline.value)
    }
  } finally {
    updatingDomain.value = null
  }
}

function addManageBoundary() {
  const val = manageBoundaryInput.value.trim()
  if (!val) return
  if (!manageRules.boundaries.includes(val)) {
    manageRules.boundaries.push(val)
  }
  manageBoundaryInput.value = ''
}

function removeManageBoundary(index: number) {
  manageRules.boundaries.splice(index, 1)
}

function addManageBannedWord() {
  manageRules.bannedWords.push({ bad: '', good: '', except: '' })
}

function removeManageBannedWord(index: number) {
  manageRules.bannedWords.splice(index, 1)
}

async function handleSaveRules() {
  if (!validateBannedWords(manageRules.bannedWords)) {
    return
  }
  savingRules.value = true
  try {
    const updated = await updateProfileRulesApi({
      bannedWords: manageRules.bannedWords.map((r) => ({
        bad: r.bad.trim(),
        good: r.good.trim(),
        except: (r.except ?? '').trim()
      })),
      boundaries: [...manageRules.boundaries]
    })
    baseline.value = updated
    syncFormFromBaseline(updated)
    ElMessage.success('表达规则与防高估边界已保存')
  } catch (err: unknown) {
    const msg =
      (err as { response?: { data?: { message?: string } } })?.response?.data?.message ||
      '保存规则失败'
    ElMessage.error(msg)
  } finally {
    savingRules.value = false
  }
}

function formatUpdatedAt(iso: string | null | undefined): string {
  if (!iso) return ''
  const date = new Date(iso)
  if (Number.isNaN(date.getTime())) return ''
  return date.toLocaleString('zh-CN', { hour12: false })
}
</script>

<template>
  <div class="max-w-5xl mx-auto space-y-6" v-loading="loading">
    <!-- ================= WIZARD MODE ================= -->
    <template v-if="mode === 'wizard' && metadata">
      <div class="bg-white rounded-2xl border border-slate-200 p-6 shadow-sm">
        <div class="flex items-start justify-between gap-4 mb-6">
          <div>
            <h2 class="text-lg font-semibold text-slate-900">
              {{ baseline?.initialized ? '重新配置个人知识基线' : '2 分钟冷启动能力定级' }}
            </h2>
            <p class="text-sm text-slate-500 mt-1">
              {{
                baseline?.initialized
                  ? '重新定级仅更新你的知识基线与偏好，原有学习记录和复习卡片会全部保留。'
                  : '告诉系统你在 6 大计算机领域的真实基础，后续讲解只用你已知的概念当跳板。'
              }}
            </p>
          </div>
          <el-button
            v-if="baseline?.initialized"
            plain
            size="small"
            data-testid="cancel-re-onboarding-btn"
            @click="cancelReOnboarding"
          >
            返回管理面板
          </el-button>
        </div>

        <el-steps :active="activeStep" finish-status="success" align-center class="mb-8">
          <el-step title="6 领域定级" description="选择 L0~L3 档位" />
          <el-step title="语言与讲解" description="设定表达偏好" />
          <el-step title="词表反选" description="标出其实还不会的词" />
          <el-step title="边界与规则" description="确认禁用词并保存" />
        </el-steps>

        <!-- Step 1: 6 Domains Tier Selection -->
        <div v-if="activeStep === 0" class="space-y-5" data-testid="wizard-step-1">
          <div
            v-for="domain in metadata.domains"
            :key="domain.key"
            class="border border-slate-200 rounded-xl p-4 bg-slate-50/50"
          >
            <div class="flex flex-wrap items-baseline justify-between gap-2 mb-3">
              <div class="font-semibold text-slate-900">{{ domain.name }}</div>
              <div class="text-xs text-slate-500">{{ domain.topics }}</div>
            </div>
            <div class="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-4 gap-2.5">
              <button
                v-for="tier in TIER_LEVELS"
                :key="tier"
                type="button"
                :data-testid="`tier-card-${domain.key}-${tier}`"
                class="text-left p-3 rounded-xl border transition-all cursor-pointer"
                :class="
                  form.tiers[domain.key] === tier
                    ? 'border-blue-600 bg-blue-50/80 ring-1 ring-blue-600'
                    : 'border-slate-200 bg-white hover:border-slate-300'
                "
                @click="form.tiers[domain.key] = tier"
              >
                <div class="flex items-center justify-between mb-1">
                  <span
                    class="text-xs font-bold px-2 py-0.5 rounded-md"
                    :class="
                      form.tiers[domain.key] === tier
                        ? 'bg-blue-600 text-white'
                        : 'bg-slate-100 text-slate-600'
                    "
                  >
                    {{ tier }}
                  </span>
                  <el-icon v-if="form.tiers[domain.key] === tier" class="text-blue-600">
                    <Check />
                  </el-icon>
                </div>
                <p class="text-xs text-slate-600 leading-relaxed">
                  {{ domain.tiers[tier] }}
                </p>
              </button>
            </div>
          </div>
        </div>

        <!-- Step 2: Languages & Scaffolds -->
        <div v-else-if="activeStep === 1" class="space-y-6" data-testid="wizard-step-2">
          <div>
            <h3 class="text-sm font-semibold text-slate-900 mb-1">熟悉的编程语言（可多选）</h3>
            <p class="text-xs text-slate-500 mb-3">
              讲解代码推演时优先使用你熟悉的语言；如果不习惯读代码，可选「尽量少用代码」。
            </p>
            <div class="flex flex-wrap gap-2 mb-3">
              <button
                v-for="lang in metadata.languageOptions"
                :key="lang"
                type="button"
                :data-testid="`lang-chip-${lang}`"
                class="px-3.5 py-1.5 rounded-full text-sm border transition-colors cursor-pointer"
                :class="
                  form.languages.includes(lang)
                    ? 'bg-blue-600 text-white border-blue-600'
                    : 'bg-white text-slate-700 border-slate-200 hover:border-blue-300'
                "
                @click="toggleLanguage(lang)"
              >
                {{ lang }}
              </button>
            </div>

            <!-- Custom languages -->
            <div class="flex items-center gap-2 max-w-md">
              <el-input
                v-model="customLanguageInput"
                size="small"
                placeholder="补充其他语言（如 SQL、Kotlin）后回车或点击添加"
                @keyup.enter="addCustomLanguage"
              />
              <el-button size="small" @click="addCustomLanguage">添加</el-button>
            </div>
            <div
              v-if="form.languages.some((l) => !metadata?.languageOptions.includes(l))"
              class="flex flex-wrap gap-1.5 mt-2"
            >
              <el-tag
                v-for="lang in form.languages.filter((l) => !metadata?.languageOptions.includes(l))"
                :key="lang"
                closable
                size="small"
                @close="toggleLanguage(lang)"
              >
                {{ lang }}
              </el-tag>
            </div>
          </div>

          <div class="pt-4 border-t border-slate-100">
            <h3 class="text-sm font-semibold text-slate-900 mb-1">
              偏好的讲解方式（至少选 1 项）
            </h3>
            <p class="text-xs text-slate-500 mb-3">
              系统会优先采用你勾选的脚手架来拆解复杂概念。
            </p>
            <div class="grid grid-cols-1 md:grid-cols-3 gap-3">
              <button
                v-for="scaffold in metadata.scaffoldOptions"
                :key="scaffold.code"
                type="button"
                :data-testid="`scaffold-card-${scaffold.code}`"
                class="text-left p-4 rounded-xl border transition-all cursor-pointer"
                :class="
                  form.scaffolds.includes(scaffold.code)
                    ? 'border-blue-600 bg-blue-50/80 ring-1 ring-blue-600'
                    : 'border-slate-200 bg-white hover:border-slate-300'
                "
                @click="toggleScaffold(scaffold.code)"
              >
                <div class="flex items-center justify-between mb-1.5">
                  <span class="font-medium text-sm text-slate-900">{{ scaffold.label }}</span>
                  <el-icon v-if="form.scaffolds.includes(scaffold.code)" class="text-blue-600">
                    <Check />
                  </el-icon>
                </div>
                <p class="text-xs text-slate-500 leading-relaxed">{{ scaffold.description }}</p>
              </button>
            </div>
          </div>
        </div>

        <!-- Step 3: Cumulative Vocab Card Wall Uncheck -->
        <div
          v-else-if="activeStep === 2"
          class="space-y-4"
          v-loading="loadingPreview"
          data-testid="wizard-step-3"
        >
          <div class="rounded-xl bg-amber-50 border border-amber-200 px-4 py-3 text-xs text-amber-900 flex items-center justify-between gap-4">
            <div class="flex items-center gap-2">
              <el-icon :size="16" class="text-amber-600 shrink-0"><WarningFilled /></el-icon>
              <span>
                下方是根据你所选档位累加生成的<strong>默认已知词表</strong>。请<strong>点击那些你其实还不熟悉的概念</strong>，系统会自动记为「待补齐（unknown）」，不会直接拿它们当已知前提跳步。
              </span>
            </div>
            <span class="shrink-0 font-semibold text-amber-800">
              已反选 {{ totalUncheckedCount }} 项
            </span>
          </div>

          <div
            v-for="domain in metadata.domains"
            :key="domain.key"
            class="border border-slate-200 rounded-xl p-4"
          >
            <div class="flex items-center justify-between mb-3">
              <div class="flex items-center gap-2">
                <span class="font-semibold text-sm text-slate-900">{{ domain.name }}</span>
                <el-tag size="small" effect="plain">{{ form.tiers[domain.key] }}</el-tag>
              </div>
              <span
                v-if="form.uncheckedVocab[domain.key].length > 0"
                class="text-xs text-rose-600 font-medium"
              >
                已反选 {{ form.uncheckedVocab[domain.key].length }} 项
              </span>
            </div>

            <div
              v-if="form.tiers[domain.key] === 'L0' || (vocabPreview[domain.key]?.length ?? 0) === 0"
              class="text-xs text-slate-400 py-1"
            >
              当前为 L0 档位，无默认已知词表，讲解将从零白话起步。
            </div>

            <div v-else class="flex flex-wrap gap-2">
              <button
                v-for="term in vocabPreview[domain.key]"
                :key="term"
                type="button"
                :data-testid="`vocab-term-${domain.key}-${term}`"
                class="px-3 py-1.5 rounded-lg text-xs font-medium border transition-all cursor-pointer"
                :class="
                  isTermUnchecked(domain.key, term)
                    ? 'bg-rose-50 border-rose-400 text-rose-700 line-through decoration-rose-400'
                    : 'bg-white border-slate-200 text-slate-700 hover:border-blue-300'
                "
                @click="toggleUncheckedTerm(domain.key, term)"
              >
                {{ term }}
                <span v-if="isTermUnchecked(domain.key, term)" class="ml-1 no-underline text-[10px]">
                  (还不会)
                </span>
              </button>
            </div>
          </div>
        </div>

        <!-- Step 4: Boundaries & Banned Words -->
        <div v-else-if="activeStep === 3" class="space-y-6" data-testid="wizard-step-4">
          <!-- Boundaries -->
          <div>
            <h3 class="text-sm font-semibold text-slate-900 mb-1">防高估边界</h3>
            <p class="text-xs text-slate-500 mb-3">
              写下容易让 AI 误以为你懂、但其实需要细讲的边界（例如「会写 SQL CRUD 不等于理解 MVCC」）。
            </p>
            <div class="flex gap-2 mb-3">
              <el-input
                v-model="wizardBoundaryInput"
                placeholder="输入一条防高估边界，如：背过三次握手不等于理解 TIME_WAIT"
                @keyup.enter="addWizardBoundary"
              />
              <el-button type="primary" plain @click="addWizardBoundary">
                <el-icon class="mr-1"><Plus /></el-icon>
                添加
              </el-button>
            </div>
            <div v-if="form.boundaries.length === 0" class="text-xs text-slate-400">
              暂无防高估边界（可留空，后续随时补充）。
            </div>
            <ul v-else class="space-y-2">
              <li
                v-for="(item, idx) in form.boundaries"
                :key="idx"
                class="flex items-center justify-between gap-3 px-3.5 py-2 rounded-lg bg-slate-50 border border-slate-200 text-sm text-slate-700"
              >
                <span>{{ item }}</span>
                <el-button
                  link
                  type="danger"
                  size="small"
                  @click="removeWizardBoundary(idx)"
                >
                  <el-icon><Delete /></el-icon>
                </el-button>
              </li>
            </ul>
          </div>

          <!-- Banned words -->
          <div class="pt-4 border-t border-slate-100">
            <div class="flex items-center justify-between mb-2">
              <div>
                <h3 class="text-sm font-semibold text-slate-900">个人禁用词与替换规则</h3>
                <p class="text-xs text-slate-500 mt-0.5">
                  禁止 AI 在讲解中使用让你反感或含糊的黑话，并指定更直白的替代说法。
                </p>
              </div>
              <div class="flex items-center gap-2">
                <el-button size="small" plain @click="resetDefaultBannedWords(form.bannedWords)">
                  恢复默认
                </el-button>
                <el-button size="small" type="primary" plain @click="addWizardBannedWord">
                  <el-icon class="mr-1"><Plus /></el-icon>
                  新增规则
                </el-button>
              </div>
            </div>

            <div class="space-y-2 mt-3">
              <div
                v-for="(rule, idx) in form.bannedWords"
                :key="idx"
                class="grid grid-cols-12 gap-2 items-center"
              >
                <el-input
                  v-model="rule.bad"
                  size="small"
                  placeholder="禁用词（必填）"
                  class="col-span-3"
                />
                <el-input
                  v-model="rule.good"
                  size="small"
                  placeholder="替换为（必填）"
                  class="col-span-4"
                />
                <el-input
                  v-model="rule.except"
                  size="small"
                  placeholder="正式术语例外（可选）"
                  class="col-span-4"
                />
                <div class="col-span-1 text-right">
                  <el-button
                    link
                    type="danger"
                    size="small"
                    @click="removeWizardBannedWord(idx)"
                  >
                    <el-icon><Delete /></el-icon>
                  </el-button>
                </div>
              </div>
            </div>
          </div>
        </div>

        <!-- Wizard Navigation Buttons -->
        <div class="mt-8 pt-4 border-t border-slate-100 flex items-center justify-between">
          <el-button v-if="activeStep > 0" @click="goPrevStep">上一步</el-button>
          <div v-else />

          <div class="flex items-center gap-3">
            <el-button
              v-if="activeStep < 3"
              type="primary"
              data-testid="wizard-next-btn"
              @click="goNextStep"
            >
              下一步
            </el-button>
            <el-button
              v-else
              type="primary"
              :loading="saving"
              data-testid="wizard-submit-btn"
              @click="handleSaveBaseline"
            >
              完成定级并保存
            </el-button>
          </div>
        </div>
      </div>
    </template>

    <!-- ================= MANAGE MODE ================= -->
    <template v-else-if="mode === 'manage' && metadata && baseline">
      <!-- Top Summary Header -->
      <div
        class="bg-white rounded-2xl border border-slate-200 p-6 shadow-sm flex flex-wrap items-center justify-between gap-4"
        data-testid="manage-panel"
      >
        <div>
          <div class="flex items-center gap-2.5">
            <h2 class="text-lg font-semibold text-slate-900">个人知识基线与表达规则</h2>
            <el-tag type="success" size="small" effect="plain">已完成定级</el-tag>
          </div>
          <p class="text-xs text-slate-500 mt-1">
            可随时单点微调任一领域档位、增删禁用词或防高估边界；
            <span v-if="baseline.updatedAt">
              最近更新：{{ formatUpdatedAt(baseline.updatedAt) }}
            </span>
          </p>
        </div>

        <el-button
          type="primary"
          plain
          data-testid="re-onboarding-btn"
          @click="startReOnboarding"
        >
          <el-icon class="mr-1"><RefreshRight /></el-icon>
          重新走定级向导
        </el-button>
      </div>

      <!-- 6 Domain Tiers Quick Edit -->
      <div class="bg-white rounded-2xl border border-slate-200 p-6 shadow-sm">
        <div class="mb-4">
          <h3 class="text-base font-semibold text-slate-900">6 大 CS 领域当前档位</h3>
          <p class="text-xs text-slate-500 mt-0.5">
            下拉选择档位后即时生效，无需重走完整向导。
          </p>
        </div>

        <div class="grid grid-cols-1 md:grid-cols-2 lg:grid-cols-3 gap-4">
          <div
            v-for="domain in metadata.domains"
            :key="domain.key"
            class="rounded-xl border border-slate-200 p-4 bg-slate-50/40 flex flex-col justify-between gap-3"
          >
            <div>
              <div class="flex items-center justify-between gap-2 mb-1">
                <span class="font-semibold text-sm text-slate-900">{{ domain.name }}</span>
                <el-select
                  :model-value="baseline.tiers[domain.key]"
                  size="small"
                  style="width: 84px"
                  :loading="updatingDomain === domain.key"
                  :data-testid="`manage-tier-select-${domain.key}`"
                  @update:model-value="(val: TierLevel) => handleSingleTierChange(domain.key, val)"
                >
                  <el-option v-for="t in TIER_LEVELS" :key="t" :label="t" :value="t" />
                </el-select>
              </div>
              <p class="text-xs text-slate-400 mb-2">{{ domain.topics }}</p>
              <p class="text-xs text-slate-600 leading-relaxed">
                {{ domain.tiers[baseline.tiers[domain.key]] }}
              </p>
            </div>
          </div>
        </div>
      </div>

      <!-- Languages, Scaffolds & Unchecked Vocab Overview -->
      <div class="grid grid-cols-1 lg:grid-cols-2 gap-6">
        <div class="bg-white rounded-2xl border border-slate-200 p-6 shadow-sm space-y-4">
          <h3 class="text-base font-semibold text-slate-900">语言与讲解偏好</h3>
          <div>
            <div class="text-xs text-slate-500 mb-2">熟悉语言</div>
            <div class="flex flex-wrap gap-1.5">
              <el-tag
                v-for="lang in baseline.languages"
                :key="lang"
                size="small"
                effect="plain"
              >
                {{ lang }}
              </el-tag>
              <span v-if="baseline.languages.length === 0" class="text-xs text-slate-400">
                未指定语言
              </span>
            </div>
          </div>
          <div>
            <div class="text-xs text-slate-500 mb-2">偏好讲解方式</div>
            <div class="flex flex-wrap gap-1.5">
              <el-tag
                v-for="code in baseline.scaffolds"
                :key="code"
                type="info"
                size="small"
              >
                {{ scaffoldLabelMap[code] || code }}
              </el-tag>
            </div>
          </div>
        </div>

        <div class="bg-white rounded-2xl border border-slate-200 p-6 shadow-sm space-y-3">
          <div class="flex items-center justify-between">
            <h3 class="text-base font-semibold text-slate-900">已反选的未知词（待补齐）</h3>
            <span class="text-xs text-slate-400">可在「重新走定级向导」中调整</span>
          </div>
          <div v-if="manageUncheckedEntries.length === 0" class="text-xs text-slate-400 py-2">
            当前没有反选的未知词，系统将按所选档位默认已知词表作为起点。
          </div>
          <div v-else class="space-y-2.5">
            <div v-for="entry in manageUncheckedEntries" :key="entry.domain">
              <div class="text-xs font-medium text-slate-600 mb-1">{{ entry.name }}</div>
              <div class="flex flex-wrap gap-1.5">
                <el-tag
                  v-for="term in entry.terms"
                  :key="term"
                  type="danger"
                  size="small"
                  effect="plain"
                >
                  {{ term }}
                </el-tag>
              </div>
            </div>
          </div>
        </div>
      </div>

      <!-- Editable Rules Section: Boundaries & Banned Words -->
      <div class="bg-white rounded-2xl border border-slate-200 p-6 shadow-sm space-y-6">
        <div class="flex items-center justify-between gap-4">
          <div>
            <h3 class="text-base font-semibold text-slate-900">个人表达规则与防高估边界</h3>
            <p class="text-xs text-slate-500 mt-0.5">
              修改后点击「保存规则」即时更新到个人知识基线。
            </p>
          </div>
          <el-button
            type="primary"
            :loading="savingRules"
            data-testid="save-rules-btn"
            @click="handleSaveRules"
          >
            保存规则
          </el-button>
        </div>

        <!-- Boundaries -->
        <div>
          <div class="text-sm font-medium text-slate-800 mb-2">防高估边界</div>
          <div class="flex gap-2 mb-3">
            <el-input
              v-model="manageBoundaryInput"
              data-testid="manage-boundary-input"
              placeholder="新增一条防高估边界..."
              @keyup.enter="addManageBoundary"
            />
            <el-button
              plain
              data-testid="manage-add-boundary-btn"
              @click="addManageBoundary"
            >
              <el-icon class="mr-1"><Plus /></el-icon>
              添加
            </el-button>
          </div>
          <div v-if="manageRules.boundaries.length === 0" class="text-xs text-slate-400">
            暂无防高估边界。
          </div>
          <ul v-else class="space-y-2">
            <li
              v-for="(item, idx) in manageRules.boundaries"
              :key="idx"
              class="flex items-center justify-between gap-3 px-3.5 py-2 rounded-lg bg-slate-50 border border-slate-200 text-sm text-slate-700"
            >
              <span>{{ item }}</span>
              <el-button link type="danger" size="small" @click="removeManageBoundary(idx)">
                <el-icon><Delete /></el-icon>
              </el-button>
            </li>
          </ul>
        </div>

        <!-- Banned words -->
        <div class="pt-4 border-t border-slate-100">
          <div class="flex items-center justify-between mb-3">
            <div class="text-sm font-medium text-slate-800">禁用词替换规则</div>
            <div class="flex items-center gap-2">
              <el-button
                size="small"
                plain
                @click="resetDefaultBannedWords(manageRules.bannedWords)"
              >
                恢复默认
              </el-button>
              <el-button size="small" type="primary" plain @click="addManageBannedWord">
                <el-icon class="mr-1"><Plus /></el-icon>
                新增规则
              </el-button>
            </div>
          </div>

          <div class="space-y-2">
            <div
              v-for="(rule, idx) in manageRules.bannedWords"
              :key="idx"
              class="grid grid-cols-12 gap-2 items-center"
            >
              <el-input
                v-model="rule.bad"
                size="small"
                placeholder="禁用词（必填）"
                class="col-span-3"
              />
              <el-input
                v-model="rule.good"
                size="small"
                placeholder="替换为（必填）"
                class="col-span-4"
              />
              <el-input
                v-model="rule.except"
                size="small"
                placeholder="正式术语例外（可选）"
                class="col-span-4"
              />
              <div class="col-span-1 text-right">
                <el-button
                  link
                  type="danger"
                  size="small"
                  @click="removeManageBannedWord(idx)"
                >
                  <el-icon><Delete /></el-icon>
                </el-button>
              </div>
            </div>
          </div>
        </div>
      </div>
    </template>
  </div>
</template>
