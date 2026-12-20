<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { Calendar, ChatDotRound, Clock, Collection, Setting, User } from '@element-plus/icons-vue'
import { useAuthStore } from '@/stores/auth'
import { guestRemainLabel } from './guestRemainLabel'

const HOVER_FINE_QUERY = '(hover: hover) and (pointer: fine)'
const GUEST_BANNER_DISMISSED_PREFIX = 'git.guestBannerDismissed.'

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

const navRef = ref<HTMLElement | null>(null)
const canHover = ref(false)
const pointerInside = ref(false)
const focusInside = ref(false)
const clickOpen = ref(false)
const nowMs = ref(Date.now())
const hiddenGuestBannerUserId = ref<number | null>(null)

let remainTimer: ReturnType<typeof window.setInterval> | undefined
let hoverMedia: MediaQueryList | null = null

const expanded = computed(
  () => focusInside.value || (canHover.value ? pointerInside.value : clickOpen.value)
)

const guestRemainText = computed(() =>
  guestRemainLabel(authStore.user?.expiresAt, nowMs.value)
)

const showGuestBanner = computed(() => {
  const user = authStore.user
  if (!user?.isGuest) return false
  if (hiddenGuestBannerUserId.value === user.id) return false
  return !readGuestBannerDismissed(user.id)
})

function guestBannerStorageKey(userId: number): string {
  return `${GUEST_BANNER_DISMISSED_PREFIX}${userId}`
}

function readGuestBannerDismissed(userId: number): boolean {
  try {
    return localStorage.getItem(guestBannerStorageKey(userId)) === '1'
  } catch {
    return false
  }
}

function dismissGuestBanner() {
  const user = authStore.user
  if (!user?.isGuest) return
  hiddenGuestBannerUserId.value = user.id
  try {
    localStorage.setItem(guestBannerStorageKey(user.id), '1')
  } catch {
    // 本次查看先隐藏；写不进去时，下次进入会再出现。
  }
}

function syncInputMode(matches: boolean, adoptPointer: boolean) {
  canHover.value = matches
  if (matches) {
    clickOpen.value = false
    pointerInside.value = adoptPointer ? (navRef.value?.matches(':hover') ?? false) : false
  } else {
    pointerInside.value = false
  }
}

function onHoverMediaChange(event: MediaQueryListEvent) {
  syncInputMode(event.matches, true)
}

function onPointerEnter() {
  if (!canHover.value) return
  pointerInside.value = true
}

function onPointerLeave() {
  if (!canHover.value) return
  pointerInside.value = false
}

function onFocusIn() {
  focusInside.value = true
}

function onFocusOut(event: FocusEvent) {
  const next = event.relatedTarget
  if (next instanceof Node && navRef.value?.contains(next)) return
  focusInside.value = false
}

function eventElement(target: EventTarget | null): Element | null {
  if (target instanceof Element) return target
  if (target instanceof Node) return target.parentElement
  return null
}

function onRailClick(event: MouseEvent) {
  if (canHover.value) return
  const element = eventElement(event.target)
  if (!element) return
  if (element.closest('a, [data-testid="logout-btn"]')) return
  clickOpen.value = true
}

function onNavItemClick(event: MouseEvent) {
  if (canHover.value) return
  clickOpen.value = false
  // 指针点链接时不把焦点留在导航里，否则会一直保持展开。
  if (event.detail > 0 && event.currentTarget instanceof HTMLElement) {
    event.currentTarget.blur()
  }
}

function onDocumentPointerDown(event: PointerEvent) {
  if (canHover.value) return
  const nav = navRef.value
  const target = event.target
  if (!nav || !(target instanceof Node) || nav.contains(target)) return
  clickOpen.value = false
}

onMounted(() => {
  if (authStore.isAuthenticated) {
    authStore.fetchMe().catch(() => {
      // 401 handled by axios interceptor
    })
  }
  nowMs.value = Date.now()
  remainTimer = window.setInterval(() => {
    nowMs.value = Date.now()
  }, 60_000)
  hoverMedia = window.matchMedia(HOVER_FINE_QUERY)
  syncInputMode(hoverMedia.matches, false)
  hoverMedia.addEventListener('change', onHoverMediaChange)
  document.addEventListener('pointerdown', onDocumentPointerDown)
})

onUnmounted(() => {
  if (remainTimer !== undefined) window.clearInterval(remainTimer)
  hoverMedia?.removeEventListener('change', onHoverMediaChange)
  document.removeEventListener('pointerdown', onDocumentPointerDown)
})

async function handleLogout() {
  authStore.logout()
  ElMessage.success('已退出登录')
  await router.push('/login')
}
</script>

<template>
  <div class="flex h-full min-h-0 bg-slate-50 text-slate-800">
    <div class="relative z-30 h-full w-[64px] shrink-0" data-testid="nav-placeholder">
      <aside
        ref="navRef"
        data-testid="app-nav"
        class="shell-nav absolute inset-y-0 left-0 flex flex-col overflow-hidden bg-white shadow-[1px_0_0_#e2e8f0]"
        :class="expanded ? 'w-[240px]' : 'w-[64px]'"
        @pointerenter="onPointerEnter"
        @pointerleave="onPointerLeave"
        @focusin="onFocusIn"
        @focusout="onFocusOut"
        @click="onRailClick"
      >
        <div class="flex h-16 shrink-0 items-center">
          <div class="flex h-16 w-[64px] shrink-0 items-center justify-center">
            <div
              class="flex h-8 w-8 items-center justify-center rounded-lg bg-blue-600 text-sm font-bold text-white"
              data-testid="nav-brand-mark"
            >
              GT
            </div>
          </div>
          <div class="min-w-0 flex-1 overflow-hidden pr-4 leading-tight">
            <div class="truncate text-sm font-semibold text-slate-900">Get-It-Tutor</div>
            <div class="truncate text-[11px] text-slate-400">CS 自适应学习辅导</div>
          </div>
        </div>

        <nav class="min-h-0 flex-1 space-y-1 overflow-y-auto overflow-x-hidden py-3">
          <router-link
            v-for="item in navItems"
            :key="item.path"
            :to="item.path"
            :aria-label="item.label"
            :data-testid="`nav-${item.path.slice(1)}`"
            class="flex h-11 w-full items-center text-sm font-medium"
            :class="
              route.path === item.path
                ? 'bg-blue-50 text-blue-700'
                : 'text-slate-600 hover:bg-slate-100 hover:text-slate-900'
            "
            @mousedown.prevent
            @click="onNavItemClick"
          >
            <span class="flex h-11 w-[64px] shrink-0 items-center justify-center">
              <el-icon :size="18">
                <component :is="item.icon" />
              </el-icon>
            </span>
            <span class="min-w-0 flex-1 truncate pr-4">{{ item.label }}</span>
          </router-link>
        </nav>

        <div
          class="mt-auto flex min-h-16 shrink-0 items-center border-t border-slate-100"
          data-testid="account-area"
        >
          <div class="flex h-16 w-[64px] shrink-0 items-center justify-center">
            <span class="relative inline-flex" aria-hidden="true">
              <el-icon :size="18"><User /></el-icon>
              <span
                v-if="authStore.isGuest"
                class="absolute -right-1 -top-1 h-2 w-2 rounded-full bg-amber-500"
                data-testid="guest-amber-dot"
              />
            </span>
          </div>
          <div class="min-w-0 flex-1 overflow-hidden pr-3 text-left">
            <div class="flex min-w-0 items-center gap-2">
              <span
                class="truncate text-sm font-medium text-slate-800"
                data-testid="current-username"
              >
                {{ authStore.user?.username }}
              </span>
              <span class="shrink-0 text-[11px] text-slate-500" data-testid="account-kind">
                {{ authStore.isGuest ? '游客' : '正式账号' }}
              </span>
            </div>
            <div class="mt-0.5 flex min-w-0 items-center gap-2">
              <span
                v-if="authStore.isGuest"
                class="truncate text-[11px] text-amber-700"
                data-testid="guest-remain"
              >
                {{ guestRemainText }}
              </span>
              <button
                type="button"
                class="shrink-0 text-xs text-slate-500 hover:text-slate-900"
                data-testid="logout-btn"
                @click="handleLogout"
              >
                退出登录
              </button>
            </div>
          </div>
        </div>
      </aside>
    </div>

    <div class="flex min-h-0 min-w-0 flex-1 flex-col" data-testid="shell-content">
      <div
        v-if="showGuestBanner"
        data-testid="guest-banner"
        class="flex items-center justify-between gap-4 border-b border-amber-200 bg-amber-50 px-6 py-2.5 text-xs text-amber-800"
      >
        <div class="flex min-w-0 items-center gap-2">
          <span class="inline-flex shrink-0" aria-hidden="true">
            <el-icon :size="15"><Clock /></el-icon>
          </span>
          <span>
            当前为临时游客账号（24 小时后自动清理），所有预置学习数据仅对当前会话可见。
          </span>
        </div>
        <button
          type="button"
          class="shrink-0 rounded-md px-1.5 py-0.5 text-sm leading-none text-amber-700 hover:bg-amber-100"
          aria-label="关闭临时账号提示"
          data-testid="dismiss-guest-banner"
          @click="dismissGuestBanner"
        >
          ✕
        </button>
      </div>

      <div
        v-if="authStore.user && !authStore.user.profileInitialized && route.path !== '/onboarding'"
        data-testid="onboarding-guide-banner"
        class="flex items-center justify-between gap-4 border-b border-blue-200 bg-blue-50 px-6 py-2.5 text-xs text-blue-900"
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

      <main class="flex min-h-0 flex-1 flex-col overflow-auto p-6">
        <router-view />
      </main>
    </div>
  </div>
</template>

<style scoped>
.shell-nav {
  transition: width 150ms ease-out;
}

@media (prefers-reduced-motion: reduce) {
  .shell-nav {
    transition-duration: 0ms;
  }
}
</style>
