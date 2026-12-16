<script setup lang="ts">
import { computed } from 'vue'
import { useRoute } from 'vue-router'
import { useAuthStore } from '@/stores/auth'

const route = useRoute()
const authStore = useAuthStore()

const title = computed(() => (route.meta.title as string) || '功能模块')
const description = computed(() => (route.meta.description as string) || '')
</script>

<template>
  <div class="max-w-4xl mx-auto">
    <div class="rounded-2xl border border-slate-200 bg-white p-8 shadow-sm">
      <div class="flex items-center justify-between gap-4 mb-4">
        <h2 class="text-xl font-semibold text-slate-900">{{ title }}</h2>
        <el-tag
          :type="authStore.user?.profileInitialized ? 'success' : 'info'"
          effect="light"
        >
          {{ authStore.user?.profileInitialized ? '已完成初始定级' : '待完成初始定级' }}
        </el-tag>
      </div>

      <p class="text-sm text-slate-600 leading-relaxed mb-6">
        {{ description }}
      </p>

      <div class="grid grid-cols-1 sm:grid-cols-3 gap-4 pt-4 border-t border-slate-100 text-sm">
        <div class="rounded-xl bg-slate-50 p-4">
          <div class="text-xs text-slate-400">当前账号</div>
          <div class="mt-1 font-medium text-slate-800">{{ authStore.user?.username }}</div>
        </div>
        <div class="rounded-xl bg-slate-50 p-4">
          <div class="text-xs text-slate-400">账号类型</div>
          <div class="mt-1 font-medium text-slate-800">
            {{ authStore.isGuest ? '独立临时游客账号（含预置种子数据）' : '正式注册账号' }}
          </div>
        </div>
        <div class="rounded-xl bg-slate-50 p-4">
          <div class="text-xs text-slate-400">数据隔离状态</div>
          <div class="mt-1 font-medium text-emerald-700">按 User ID 独立隔离</div>
        </div>
      </div>
    </div>
  </div>
</template>
