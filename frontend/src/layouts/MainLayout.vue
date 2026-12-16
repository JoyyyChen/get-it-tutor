<script setup lang="ts">
import { computed, onMounted } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import {
  ChatDotRound,
  Collection,
  Calendar,
  Setting,
  User,
  SwitchButton,
  Clock
} from '@element-plus/icons-vue'
import { useAuthStore } from '@/stores/auth'

const route = useRoute()
const router = useRouter()
const authStore = useAuthStore()

const navItems = [
  { path: '/workspace', label: '辅导工作台', icon: ChatDotRound },
  { path: '/cards', label: '知识卡片', icon: Collection },
  { path: '/review', label: '间隔复习', icon: Calendar },
  { path: '/onboarding', label: '定级与规则', icon: Setting },
  { path: '/profile', label: '个人档案', icon: User }
]

const currentTitle = computed(() => (route.meta.title as string) || '辅导工作台')

const guestRemainingText = computed(() => {
  const expiresAt = authStore.user?.expiresAt
  if (!expiresAt) return '24 小时后自动清理'
  const diffMs = new Date(expiresAt).getTime() - Date.now()
  if (Number.isNaN(diffMs) || diffMs <= 0) return '即将过期清理'
  const hours = Math.floor(diffMs / (1000 * 60 * 60))
  const minutes = Math.floor((diffMs % (1000 * 60 * 60)) / (1000 * 60))
  return `剩余约 ${hours} 小时 ${minutes} 分钟后自动清理`
})

onMounted(() => {
  if (authStore.isAuthenticated) {
    authStore.fetchMe().catch(() => {
      // 401 handled by axios interceptor
    })
  }
})

async function handleLogout() {
  authStore.logout()
  ElMessage.success('已退出登录')
  await router.push('/login')
}
</script>

<template>
  <div class="min-h-screen flex bg-slate-50 text-slate-800">
    <!-- Sidebar -->
    <aside class="w-60 shrink-0 bg-white border-r border-slate-200 flex flex-col">
      <div class="h-16 px-5 flex items-center gap-2.5 border-b border-slate-100">
        <div
          class="w-8 h-8 rounded-lg bg-blue-600 text-white font-bold text-sm flex items-center justify-center"
        >
          GT
        </div>
        <div>
          <div class="text-sm font-semibold text-slate-900 leading-tight">Get-It-Tutor</div>
          <div class="text-[11px] text-slate-400">CS 自适应学习辅导</div>
        </div>
      </div>

      <nav class="flex-1 px-3 py-4 space-y-1">
        <router-link
          v-for="item in navItems"
          :key="item.path"
          :to="item.path"
          class="flex items-center gap-3 px-3 py-2.5 rounded-xl text-sm font-medium transition-colors"
          :class="
            route.path === item.path
              ? 'bg-blue-50 text-blue-700'
              : 'text-slate-600 hover:bg-slate-100 hover:text-slate-900'
          "
        >
          <el-icon :size="18">
            <component :is="item.icon" />
          </el-icon>
          <span>{{ item.label }}</span>
        </router-link>
      </nav>

      <div class="p-4 border-t border-slate-100 text-xs text-slate-400">
        MVP Stage 1 · 记忆驱动学习
      </div>
    </aside>

    <!-- Main Area -->
    <div class="flex-1 flex flex-col min-w-0">
      <!-- Guest Banner -->
      <div
        v-if="authStore.isGuest"
        data-testid="guest-banner"
        class="bg-amber-50 border-b border-amber-200 px-6 py-2.5 flex items-center justify-between gap-4 text-xs text-amber-800"
      >
        <div class="flex items-center gap-2">
          <el-icon :size="15"><Clock /></el-icon>
          <span>
            当前为临时游客账号（24 小时后自动清理）· {{ guestRemainingText }}，所有预置学习数据仅对当前会话可见。
          </span>
        </div>
        <span class="font-mono text-[11px] bg-amber-100 px-2 py-0.5 rounded-md">
          {{ authStore.user?.username }}
        </span>
      </div>

      <!-- Onboarding Guide Banner -->
      <div
        v-if="authStore.user && !authStore.user.profileInitialized && route.path !== '/onboarding'"
        data-testid="onboarding-guide-banner"
        class="bg-blue-50 border-b border-blue-200 px-6 py-2.5 flex items-center justify-between gap-4 text-xs text-blue-900"
      >
        <span>
          尚未完成能力定级：花 2 分钟设定你的 6 领域知识基线与表达规则，让后续讲解更贴合你的真实水平。
        </span>
        <el-button
          type="primary"
          size="small"
          data-testid="go-onboarding-btn"
          @click="router.push('/onboarding')"
        >
          去完成定级
        </el-button>
      </div>

      <!-- Top Header -->
      <header
        class="h-16 bg-white border-b border-slate-200 px-6 flex items-center justify-between shrink-0"
      >
        <h1 class="text-base font-semibold text-slate-900">{{ currentTitle }}</h1>

        <div class="flex items-center gap-4">
          <div class="flex items-center gap-2 text-sm text-slate-600">
            <span class="font-medium text-slate-800" data-testid="current-username">
              {{ authStore.user?.username }}
            </span>
            <el-tag v-if="authStore.isGuest" size="small" type="warning" effect="plain">
              游客
            </el-tag>
            <el-tag v-else size="small" type="info" effect="plain">
              正式账号
            </el-tag>
          </div>

          <el-button
            size="small"
            plain
            data-testid="logout-btn"
            @click="handleLogout"
          >
            <el-icon class="mr-1"><SwitchButton /></el-icon>
            退出登录
          </el-button>
        </div>
      </header>

      <!-- Page Content -->
      <main class="flex-1 p-6 overflow-auto">
        <router-view />
      </main>
    </div>
  </div>
</template>
