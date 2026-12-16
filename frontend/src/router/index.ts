import { createRouter, createWebHistory } from 'vue-router'
import { useAuthStore } from '@/stores/auth'
import MainLayout from '@/layouts/MainLayout.vue'
import LoginView from '@/views/LoginView.vue'
import PlaceholderModuleView from '@/views/PlaceholderModuleView.vue'

const router = createRouter({
  history: createWebHistory(),
  routes: [
    {
      path: '/login',
      name: 'login',
      component: LoginView,
      meta: { public: true, title: '登录 · Get-It-Tutor' }
    },
    {
      path: '/',
      component: MainLayout,
      redirect: '/workspace',
      meta: { requiresAuth: true },
      children: [
        {
          path: 'workspace',
          name: 'workspace',
          component: PlaceholderModuleView,
          meta: {
            requiresAuth: true,
            title: '辅导工作台',
            description: '苏格拉底式分步诊断与讲解工作台（将在第 3 次变更接入 DeepSeek SSE 流式辅导与双路检索）。'
          }
        },
        {
          path: 'cards',
          name: 'cards',
          component: PlaceholderModuleView,
          meta: {
            requiresAuth: true,
            title: '知识卡片',
            description: '结构化正反面复习卡片与 Mermaid 因果图展示（将在第 4 次变更接入）。'
          }
        },
        {
          path: 'review',
          name: 'review',
          component: PlaceholderModuleView,
          meta: {
            requiresAuth: true,
            title: '间隔复习',
            description: '莱特纳 6 盒间隔复习看板与三阶渐进唤醒（将在第 5 次变更接入）。'
          }
        },
        {
          path: 'onboarding',
          name: 'onboarding',
          component: PlaceholderModuleView,
          meta: {
            requiresAuth: true,
            title: '定级与规则',
            description: '6 领域能力定级、默认词表反选、禁用词与防高估边界配置（将在第 2 次变更接入）。'
          }
        },
        {
          path: 'profile',
          name: 'profile',
          component: PlaceholderModuleView,
          meta: {
            requiresAuth: true,
            title: '个人档案',
            description: '知识掌握状态全景、6 领域雷达图与学习统计（将在第 6 次变更接入）。'
          }
        }
      ]
    },
    {
      path: '/:pathMatch(.*)*',
      redirect: '/workspace'
    }
  ]
})

router.beforeEach(async (to) => {
  const authStore = useAuthStore()

  if (to.meta.requiresAuth && !authStore.isAuthenticated) {
    return { path: '/login', query: { redirect: to.fullPath } }
  }

  if (to.path === '/login' && authStore.isAuthenticated) {
    return { path: '/workspace' }
  }

  if (to.meta.requiresAuth && authStore.isAuthenticated && !authStore.user) {
    try {
      await authStore.fetchMe()
    } catch {
      authStore.clearAuth()
      return { path: '/login' }
    }
  }

  return true
})

export default router
